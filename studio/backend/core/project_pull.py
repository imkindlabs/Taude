# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""What a chat's work comes to, and the pull request it went into.

A chat keeps the pull request it opened, whether a person pressed the button or the model did it, so a
list can show how it stands without asking GitHub for every row."""

from __future__ import annotations

import re
import sqlite3
import threading
import time
from pathlib import Path
from typing import Any, Iterable, Optional

from core import github_account, project_files, project_git
from core.github_account import GitHubError
from core.project_git import GitRefused
from storage.studio_db import connect_studio_db
from utils.paths import ensure_dir, studio_db_path

LIVE = ("open", "draft")
TITLE_CHARS = 250
TEXT_CHARS = 60_000
COMMITS = 30
_FRESH_SECONDS = 45.0
_ROUND_SECONDS = 240.0
_ADDRESS = re.compile(r"(?:https://)?(?:www\.)?github\.com/([\w.-]+/[\w.-]+?)(?:\.git)?/?", re.IGNORECASE)
_OPENED = re.compile(r"Opened pull request #(\d+), .+?: https://github\.com/([\w.-]+/[\w.-]+)/pull/\d+")

_lock = threading.RLock()
_ready: set[Path] = set()
_revision = 0
_last_round = 0.0


def _connect() -> sqlite3.Connection:
    path = studio_db_path()
    ensure_dir(path.parent)
    conn = connect_studio_db(path, timeout = 5.0)
    conn.row_factory = sqlite3.Row
    key = path.resolve()
    with _lock:
        if key not in _ready:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS chat_pull_requests (
                    thread_id TEXT PRIMARY KEY,
                    repository TEXT NOT NULL,
                    number INTEGER NOT NULL,
                    title TEXT NOT NULL,
                    state TEXT NOT NULL,
                    url TEXT NOT NULL,
                    head TEXT,
                    base TEXT,
                    sha TEXT,
                    added INTEGER,
                    removed INTEGER,
                    looked_at REAL NOT NULL,
                    conflicts INTEGER,
                    checks TEXT
                ) WITHOUT ROWID
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS pull_request_tries (
                    repository TEXT NOT NULL,
                    number INTEGER NOT NULL,
                    tries INTEGER NOT NULL,
                    sha TEXT,
                    PRIMARY KEY (repository, number)
                ) WITHOUT ROWID
                """
            )
            there = {row["name"] for row in conn.execute("PRAGMA table_info(chat_pull_requests)")}
            for name, kind in (("conflicts", "INTEGER"), ("checks", "TEXT")):
                if name not in there:
                    conn.execute(f"ALTER TABLE chat_pull_requests ADD COLUMN {name} {kind}")
            conn.commit()
            _ready.add(key)
    return conn


def revision() -> int:
    """How often a kept pull request has changed, so a list that is followed knows to look again."""
    return _revision


def stirred() -> None:
    """Something was sent without anybody asking: whoever looks at the project should look again."""
    global _revision
    with _lock:
        _revision += 1


def _state(pull: dict) -> str:
    if pull.get("merged") or pull.get("merged_at"):
        return "merged"
    if pull.get("state") == "closed":
        return "closed"
    return "draft" if pull.get("draft") else "open"


def _shape(repository: str, pull: dict) -> dict:
    return {
        "repository": repository,
        "number": int(pull["number"]),
        "title": str(pull.get("title") or ""),
        "state": _state(pull),
        "url": f"{github_account.WEB}/{repository}/pull/{int(pull['number'])}",
        "head": (pull.get("head") or {}).get("ref"),
        "base": (pull.get("base") or {}).get("ref"),
        "sha": (pull.get("head") or {}).get("sha"),
        "added": pull.get("additions"),
        "removed": pull.get("deletions"),
        # GitHub works this out only once asked; until it knows, it says nothing.
        "conflicts": 1 if _state(pull) in LIVE and pull.get("mergeable") is False else 0,
        "checks": None,
    }


_WENT_WELL = {"success", "neutral", "skipped"}


def _checks(repository: str, sha: Optional[str]) -> Optional[str]:
    """How the automatic checks of a commit stand: "failed", "running" or "passed"; None without any."""
    if not sha:
        return None
    try:
        path = f"/repos/{repository}/commits/{sha}"
        runs = github_account.request("GET", f"{path}/check-runs", params = {"per_page": 100})["check_runs"]
        # Older services report to another place; "pending" there also stands for nothing at all.
        told = github_account.request("GET", f"{path}/status")
        ends = [run["conclusion"] if run["status"] == "completed" else None for run in runs]
        ends += [{"success": "success", "pending": None}.get(one["state"], "failure") for one in told["statuses"]]
    except (GitHubError, KeyError, TypeError):
        return None  # this sign-in may not see them
    if not ends:
        return None
    if any(end is not None and end not in _WENT_WELL for end in ends):
        return "failed"
    return "running" if None in ends else "passed"


def _keep(thread_id: str, found: dict) -> dict:
    global _revision
    names = [*found, "looked_at"]
    conn = _connect()
    try:
        before = conn.execute("SELECT * FROM chat_pull_requests WHERE thread_id = ?", (thread_id,)).fetchone()
        with conn:
            conn.execute(
                f"INSERT OR REPLACE INTO chat_pull_requests (thread_id, {', '.join(names)}) "
                f"VALUES ({', '.join('?' * (len(names) + 1))})",
                (thread_id, *found.values(), time.time()),
            )
    finally:
        conn.close()
    if before is None or any(before[key] != value for key, value in found.items()):
        with _lock:
            _revision += 1
    return found


def kept(thread_ids: Optional[Iterable[str]] = None) -> dict[str, dict]:
    """The pull request of each chat that has one."""
    conn = _connect()
    try:
        rows = conn.execute("SELECT * FROM chat_pull_requests").fetchall()
    finally:
        conn.close()
    wanted = None if thread_ids is None else set(thread_ids)
    return {row["thread_id"]: dict(row) for row in rows if wanted is None or row["thread_id"] in wanted}


def tries() -> dict[tuple[str, int], tuple[int, Optional[str]]]:
    """How often a chat was sent to the failed checks of a pull request since they last passed, and the commit
    it was sent for."""
    conn = _connect()
    try:
        rows = conn.execute("SELECT * FROM pull_request_tries").fetchall()
    finally:
        conn.close()
    return {(row["repository"], row["number"]): (row["tries"], row["sha"]) for row in rows}


def keep_tries(pull: dict, count: int, sha: Optional[str]) -> None:
    where = (pull["repository"], pull["number"])
    conn = _connect()
    try:
        with conn:
            conn.execute("DELETE FROM pull_request_tries WHERE repository = ? AND number = ?", where)
            if count:
                conn.execute("INSERT INTO pull_request_tries VALUES (?, ?, ?, ?)", (*where, count, sha))
    finally:
        conn.close()


def _asked(repository: str, number: int) -> dict:
    found = _shape(repository, github_account.request("GET", f"/repos/{repository}/pulls/{number}"))
    if found["state"] in LIVE:
        found["checks"] = _checks(repository, found["sha"])
    return found


def notice(thread_id: str) -> None:
    """The model may have opened a pull request in this chat: its tool says so in one fixed sentence."""
    from storage import studio_db

    conn = studio_db.get_connection()
    try:
        rows = conn.execute(
            "SELECT content_json FROM chat_messages WHERE thread_id = ? AND role = 'assistant' "
            "AND content_json LIKE '%Opened pull request #%' ORDER BY created_at DESC LIMIT 3",
            (thread_id,),
        ).fetchall()
    finally:
        conn.close()
    for row in rows:
        told = _OPENED.findall(row["content_json"])
        if told:
            number, repository = int(told[-1][0]), told[-1][1]
            known = kept([thread_id]).get(thread_id)
            if known and (known["number"], known["repository"]) == (number, repository):
                return
            try:
                _keep(thread_id, _asked(repository, number))
            except (GitHubError, KeyError, TypeError, ValueError):
                pass
            return


def refresh(thread_id: str, known: dict, older_than: Optional[float] = None) -> dict:
    wait = _FRESH_SECONDS if older_than is None else older_than
    if known["state"] == "merged" or time.time() - known["looked_at"] < wait:
        return known
    try:
        return _keep(thread_id, _asked(known["repository"], known["number"]))
    except (GitHubError, KeyError, TypeError, ValueError):
        return known


def refresh_live() -> None:
    """Asks GitHub about the open ones again, now and then, while somebody looks at the list."""
    global _last_round
    with _lock:
        if time.monotonic() - _last_round < _ROUND_SECONDS:
            return
        _last_round = time.monotonic()
    if not github_account.connected():
        return
    live = {key: pull for key, pull in kept().items() if pull["state"] in LIVE}
    for thread_id, pull in list(live.items())[:20]:
        refresh(thread_id, pull, _ROUND_SECONDS / 2)


def public(pull: dict) -> dict:
    names = ("repository", "number", "title", "state", "url", "head", "base", "sha", "added", "removed", "checks")
    shown = {key: pull[key] for key in names if pull.get(key) is not None}
    return {**shown, "conflicts": True} if pull.get("conflicts") else shown


def _of_branch(repository: str, branch: str) -> Optional[dict]:
    """The newest pull request of a branch, for work that was sent from somewhere else."""
    owner = repository.partition("/")[0]
    asked = {"head": f"{owner}:{branch}", "state": "all", "sort": "created", "direction": "desc", "per_page": 1}
    try:
        found = github_account.request("GET", f"/repos/{repository}/pulls", params = asked)
        return _asked(repository, found[0]["number"]) if found else None
    except (GitHubError, KeyError, TypeError, ValueError, IndexError):
        return None


def _subjects(root: str, base: str) -> list[str]:
    """What was saved on this branch, oldest first."""
    for ref in (f"refs/remotes/origin/{base}", f"refs/heads/{base}"):
        try:
            out = project_git._read(root, "log", "--no-merges", "--reverse", "--format=%s", f"{ref}..HEAD", "--")
        except GitRefused:
            continue
        return [line for line in out.decode("utf-8", "replace").splitlines() if line.strip()]
    return []


def _saved_lines(root: str, base: str) -> Optional[tuple[int, int]]:
    """Lines added and removed by what was saved on this branch: what its pull request will show."""
    for ref in (f"refs/remotes/origin/{base}", f"refs/heads/{base}"):
        try:
            out = project_git._read(
                root, "diff", *project_files._DIFF_FLAGS, "-M", "--numstat", "-z", f"{ref}...HEAD", "--"
            )
        except GitRefused:
            continue
        counts = project_files._parse_numstat(out)[0].values()
        return sum(added for added, _ in counts), sum(removed for _, removed in counts)
    return None


def look(root: str, thread_id: Optional[str] = None, title: str = "") -> dict:
    """What the work on this folder's branch comes to, and what can be done with it."""
    changes = project_files.git_changes(root, "branch", counts = True)
    if not changes["repo"]:
        return {"repo": False}
    base, branch = changes.get("base"), changes.get("branch")
    try:
        state = project_git.state(root)
    except GitRefused:
        state = None
    # Large files, files with secrets and what tools made are never sent, so they do not count.
    stays = {*state["large"], *state["secret"], *state["made"]} if state else set()
    counted = [change for change in changes["changes"] if change["path"] not in stays]
    out: dict[str, Any] = {
        "repo": True,
        "branch": branch,
        "base": base,
        "files": len(counted),
        "added": sum(change.get("added") or 0 for change in counted),
        "removed": sum(change.get("removed") or 0 for change in counted),
    }
    pull = None
    if thread_id:
        known = kept([thread_id]).get(thread_id)
        if known is None:
            notice(thread_id)
            known = kept([thread_id]).get(thread_id)
        pull = refresh(thread_id, known) if known else None
    if state is None:
        return {**out, "pull": public(pull)} if pull else out
    address = _ADDRESS.fullmatch(state["remoteUrl"] or "")
    # Not saved yet, of what a commit would take.
    out.update(changed = max(0, state["changed"] - state["leftOut"]), head = state["head"])
    if address:
        out["repository"] = address[1]
    connected = github_account.connected()
    if pull is None and address and connected and base and state["published"]:
        found = _of_branch(address[1], branch)
        # One that is over belongs to work that is over, unless nothing was added since.
        if found and (found["state"] in LIVE or found["sha"] == state["head"]):
            pull = _keep(thread_id, found) if thread_id else found
    if pull is not None:
        out["pull"] = public(pull)
        if pull["state"] in LIVE or pull.get("sha") == state["head"] or pull.get("head") != branch:
            return out
    if not address:
        out["why"] = "no_github"
    elif not base:
        out["why"] = "main"
    else:
        subjects = _subjects(root, base)
        if not subjects:
            out["why"] = "nothing_saved"
        elif not connected:
            out["why"] = "not_connected"
        else:
            # What is not saved yet stays here, so it is not in the count either.
            if lines := _saved_lines(root, base):
                out["added"], out["removed"] = lines
            out["ready"] = {
                "title": (subjects[0] if len(subjects) == 1 else title or subjects[-1])[:TITLE_CHARS],
                "text": "" if len(subjects) == 1 else "\n".join(f"- {line}" for line in subjects[:COMMITS]),
                "url": state["remoteUrl"],
                "sends": state["ahead"] > 0 or not state["published"],
            }
    return out


def open_one(
    repo: project_git.Repo,
    thread_id: Optional[str],
    *,
    head: str,
    url: str,
    title: str,
    text: str,
    base: str,
    draft: bool,
) -> dict:
    """Sends the branch, when GitHub does not have all of it yet, and opens the pull request."""
    state = project_git.state(repo.root)
    branch, address = state["branch"], _ADDRESS.fullmatch(state["remoteUrl"] or "")
    # The person agreed to exactly this work going to exactly this place.
    if state["head"] != head or state["remoteUrl"] != url or not address:
        raise GitRefused("changed")
    if not branch or branch == base:
        raise GitRefused("main")
    if state["incoming"]:
        raise GitRefused("rejected")
    if state["ahead"] or not state["published"]:
        project_git.push(repo, branch, head, url)
    asked = {"title": title, "body": text, "head": branch, "base": base, "draft": draft}
    made = _shape(address[1], github_account.request("POST", f"/repos/{address[1]}/pulls", json = asked))
    if made["added"] is None:
        try:
            made = _asked(address[1], made["number"])
        except (GitHubError, KeyError, TypeError, ValueError):
            pass
    return public(_keep(thread_id, made) if thread_id else made)


def merge(repository: str, number: int, sha: str, method: str) -> dict:
    """Merges it as it was shown: with a commit that came in between, GitHub says no."""
    github_account.request(
        "PUT", f"/repos/{repository}/pulls/{number}/merge", json = {"merge_method": method, "sha": sha}
    )
    found = _asked(repository, number)
    for thread_id, pull in kept().items():
        if (pull["repository"], pull["number"]) == (repository, number):
            _keep(thread_id, found)
    return public(found)


def forget(thread_id: str) -> None:
    conn = _connect()
    try:
        with conn:
            conn.execute("DELETE FROM chat_pull_requests WHERE thread_id = ?", (thread_id,))
    finally:
        conn.close()
