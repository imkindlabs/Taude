# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Pull requests that look after themselves, once Settings > Code says so: a turn's new commits get one, and a chat
is sent to the failed checks of its own.

Nobody watches such a turn, so it never has full access, and whatever is risky waits for an answer as always. What it
changed is committed and sent from here: to the branch of that pull request, and nowhere else.

A project can also have all of its work sent to GitHub after every turn, so that a rented computer never holds the
only copy. That goes to a branch of its own and never to the main one."""

from __future__ import annotations

import asyncio
import re
import threading
import uuid
from dataclasses import dataclass
from typing import Any, Optional

from core import code_choices, project_git, project_pull
from core.github_account import GitHubError
from core.project_files import ProjectPathError
from core.project_git import GitRefused
from loggers import get_logger
from utils.account_context import OWNER, arun_as, is_owner_context, via_api_key_context
from utils.brand import BRAND_NAME

logger = get_logger(__name__)

# Settings names the number: FIX_TRIES in chat-preferences-store.ts.
TRIES = 3
_ROUND_SECONDS = 240.0
_REFUSED = (GitRefused, GitHubError, ProjectPathError, KeyError, OSError, TypeError, ValueError)

ASK = (
    "The checks of pull request #{number} in {repository} failed. The attached file says which, and why. Find the "
    "cause, fix it in this folder and run the same checks here. Don't commit or push: what you change is committed "
    "and sent to the pull request when you are done. If the cause is not in this code, change nothing and say so. "
    "Answer in the language of this chat."
)


@dataclass
class _Fix:
    """A turn that is out to repair a pull request."""

    thread_id: str
    pull: dict
    root: str
    # Files git did not know before: whatever becomes of them, they are the person's.
    strangers: frozenset[str]
    # How often it was tried before, and for which commit.
    tried: tuple[int, Optional[str]] = (0, None)


_app: Any = None
_fixing: dict[str, _Fix] = {}
_jobs: set[asyncio.Task] = set()
_opening = threading.Lock()


def turn_ended(run: dict, status: str) -> None:
    """Called for every turn that is over. What follows from it goes on beside everything else."""
    if _app is None or not is_owner_context() or via_api_key_context():
        return
    fix = _fixing.pop(run["id"], None)
    if fix and status != "completed":
        return
    job = asyncio.create_task(_send(fix, run) if fix else _follow(run, status))
    _jobs.add(job)
    job.add_done_callback(_jobs.discard)


async def keep(app: Any) -> None:
    """With the app: looks at the open ones every few minutes."""
    global _app
    _app = app
    try:
        while True:
            await asyncio.sleep(_ROUND_SECONDS)
            try:
                await arun_as(OWNER, _round())
            except Exception:  # noqa: BLE001 - the next round may go well
                logger.exception("pull_requests.round_failed")
    finally:
        _app = None


async def _follow(run: dict, status: str) -> None:
    await _keep_on_github(run, status)
    if status == "completed":
        await _open_for(run)


def _folder(thread_id: str) -> Optional[tuple[dict, str]]:
    """The chat and the folder of the person's it works in."""
    from fastapi import HTTPException

    from routes.chat_history import _project_files_root
    from storage import studio_db

    thread = studio_db.get_chat_thread(thread_id)
    if not thread or thread.get("archived") or not thread.get("projectId"):
        return None
    try:
        root, chosen = _project_files_root(thread["projectId"])
    except HTTPException:
        return None
    return (thread, root) if chosen else None


def _writing(root: str):
    from routes.project_git import _tool_running

    return project_git.writing(root, busy = _tool_running)


# --- Sending as it goes -------------------------------------------------------------------------


async def _keep_on_github(run: dict, status: str) -> None:
    try:
        found = await asyncio.to_thread(_sent_from, run["threadId"])
        if found is None:
            return
        thread, root = found
        # The model reads these to find words for them, so none may be one that stays here.
        paths = await asyncio.to_thread(project_git.savable, root)
        # What was stopped halfway is worth as much on another disk. It is only not worth asking for words.
        words = await _words(thread["id"], root, paths) if status == "completed" else ""
        if await asyncio.to_thread(_save_and_send, thread, root, words or "Work in progress"):
            project_pull.stirred()
    except _REFUSED as error:
        # It stays saved here, and the chat's Changes page still has the button.
        logger.info("work.not_sent", error = type(error).__name__, code = getattr(error, "code", None))


def _sent_from(thread_id: str) -> Optional[tuple[dict, str]]:
    from routes.project_git import _replying
    from storage import studio_db

    found = _folder(thread_id)
    if found is None:
        return None
    inside = found[0]["projectId"]
    if not (studio_db.get_chat_project(inside) or {}).get("sendsWork"):
        return None
    # Another chat is in the middle of something in the same folder. Its end sends the work of both.
    return None if set(_replying(inside)) - {thread_id} else found


def _save_and_send(thread: dict, root: str, words: str) -> bool:
    from core.inference.github_tool import name_author

    with _writing(root) as repo:
        state = project_git.state(root)
        if not state["branch"] or state["operation"] or not project_pull._ADDRESS.fullmatch(state["remoteUrl"] or ""):
            return False
        new = project_git.savable(root)
        if not new and not state["ahead"]:
            return False
        # An empty repository gets its first commit on the main branch: there is nothing yet to branch off from.
        if state["mainBranch"] and state["head"]:
            project_git.switch(repo, _new_branch(repo, thread.get("title") or ""), create = True)
            # What this chat did before is over, and the new branch gets a pull request of its own.
            project_pull.forget(thread["id"])
        if new:
            name_author(repo)
            project_git.commit(repo, words, new, state["head"])
        state = project_git.state(root)
        if state["ahead"]:
            project_git.push(repo, state["branch"], state["head"], state["remoteUrl"])
    return True


def come_home(thread_id: str) -> None:
    """Merged work is finished work: the folder goes back to the branch it went into, as that is on GitHub now, or the
    next task would start from the old one."""
    from core.linked_devices.overview import branch_of
    from routes.project_git import _replying

    pull = project_pull.kept([thread_id]).get(thread_id)
    found = _sent_from(thread_id) if pull else None
    if found is None or branch_of(found[1]) != pull["head"] or _replying(found[0]["projectId"]):
        return
    root = found[1]
    pull = project_pull.refresh(thread_id, pull, _ROUND_SECONDS / 2)
    if pull["state"] != "merged":
        return
    with _writing(root) as repo:
        state = project_git.state(root)
        address = project_pull._ADDRESS.fullmatch(state["remoteUrl"] or "")
        if not address or address[1].lower() != pull["repository"].lower() or state["operation"]:
            return
        # Something was added after the merge: that is not finished yet.
        if state["branch"] != pull["head"] or state["head"] != pull["sha"] or project_git.savable(root):
            return
        base = pull["base"]
        here = project_git._ref_exists(repo, f"refs/heads/{base}")
        project_git.switch(repo, base, remote = None if here else state["remote"])
        project_git.pull(repo, base)
    project_pull.stirred()


def merged(repository: str, number: int) -> None:
    for thread_id, pull in project_pull.kept().items():
        if (pull["repository"], pull["number"]) == (repository, number):
            _try_to_come_home(thread_id)


def _try_to_come_home(thread_id: str) -> None:
    try:
        come_home(thread_id)
    except _REFUSED as error:
        logger.info("work.not_home", error = type(error).__name__, code = getattr(error, "code", None))


def _all_come_home() -> None:
    for thread_id in project_pull.kept():
        _try_to_come_home(thread_id)


def _new_branch(repo: Any, title: str) -> str:
    """Named after the chat, below the prefix from Settings or the app's own name."""
    plain = "-".join(re.findall(r"[^\W_]+", title.lower()))[:40].strip("-") or "work"
    name = code_choices.with_prefix(plain)
    name = name if "/" in name else f"{BRAND_NAME.lower()}/{name}"
    for again in range(1, 1000):
        one = name if again == 1 else f"{name}-{again}"
        if not any(project_git._ref_exists(repo, f"refs/{where}/{one}") for where in ("heads", "remotes/origin")):
            return one
    raise GitRefused("branch_name")


# --- Opening ------------------------------------------------------------------------------------


async def _open_for(run: dict) -> None:
    try:
        await asyncio.to_thread(_open, run["threadId"], run["createdAt"])
    except _REFUSED as error:
        # The button in the chat is still there, and tells the person what is in the way.
        logger.info("pull_requests.not_opened", error = type(error).__name__, code = getattr(error, "code", None))


def _open(thread_id: str, since: int) -> Optional[dict]:
    how = code_choices.opens_pulls()
    found = _folder(thread_id) if how else None
    if found is None:
        return None
    thread, root = found
    with _opening:
        # Older commits are not this turn's work, and nobody was thinking of them now.
        newest = project_git._read(root, "log", "-1", "--format=%ct", "HEAD", "--")
        if int(newest) * 1000 + 999 < since:
            return None
        work = project_pull.look(root, thread_id, thread.get("title") or "")
        ready = work.get("ready")
        if not ready:
            return None
        with _writing(root) as repo:
            return project_pull.open_one(
                repo,
                thread_id,
                head = work["head"],
                url = ready["url"],
                title = ready["title"],
                text = ready["text"],
                base = work["base"],
                draft = how == "draft",
            )


# --- Fixing -------------------------------------------------------------------------------------


async def _round() -> None:
    # Merged on GitHub's own pages, perhaps.
    await asyncio.to_thread(_all_come_home)
    if not await asyncio.to_thread(code_choices.fixes_pulls):
        return
    # One in a round: they share the model.
    found = await asyncio.to_thread(_next_fix)
    if found is not None:
        await _start(*found)


def _next_fix() -> Optional[tuple[_Fix, str]]:
    from core.inference.github_tool import failed_checks

    project_pull.refresh_live()
    tries = project_pull.tries()
    for thread_id, pull in project_pull.kept().items():
        count, sha = tries.get((pull["repository"], pull["number"]), (0, None))
        if count and (pull["state"] not in project_pull.LIVE or pull["checks"] == "passed"):
            project_pull.keep_tries(pull, 0, None)
        # The same commit fails the same way: only what a fix changed is worth another look.
        if pull["state"] not in project_pull.LIVE or pull["checks"] != "failed" or sha == pull["sha"] or count >= TRIES:
            continue
        try:
            fix = _ready(thread_id, pull)
            if fix is not None:
                fix.tried = count, sha
                return fix, failed_checks(pull["repository"], pull["sha"])
        except _REFUSED:
            continue
    return None


def _ready(thread_id: str, pull: dict) -> Optional[_Fix]:
    """A fix can begin: the folder is exactly what was checked, and a model is there that can work in it."""
    from core.linked_devices import turns
    from routes.inference import _connection_model_ref
    from routes.project_git import _replying

    found = _folder(thread_id)
    if found is None:
        return None
    thread, root = found
    if _replying(thread["projectId"]) or turns._settings(thread, None).get("permissionMode") == "plan":
        return None
    if not _connection_model_ref(thread.get("modelId") or ""):
        loaded = turns.loaded_model()
        if loaded is None or not loaded["tools"]:
            return None
    if not _is_checked_out(project_git.state(root), pull, pull["sha"]):
        return None
    changed, unknown = project_git.differing(root)
    return None if changed else _Fix(thread_id, pull, root, frozenset(unknown))


def _is_checked_out(state: dict, pull: dict, head: str) -> bool:
    address = project_pull._ADDRESS.fullmatch(state["remoteUrl"] or "")
    return (
        address is not None
        and address[1].lower() == pull["repository"].lower()
        and (state["branch"], state["head"]) == (pull["head"], head)
        and not state["operation"]
        and not state["incoming"]
    )


async def _start(fix: _Fix, why: str) -> None:
    from fastapi import HTTPException

    from core.linked_devices import access, turns
    from storage import studio_db

    run_id, message_id = uuid.uuid4().hex, uuid.uuid4().hex
    turn = turns.Turn(
        text = ASK.format(**fix.pull),
        threadId = fix.thread_id,
        messageId = message_id,
        runId = run_id,
        attachments = [turns.Attached(name = "failed-checks.txt", type = "text/plain", text = why)],
    )
    subject, zone = await asyncio.to_thread(_whose, fix.thread_id)
    await asyncio.to_thread(project_pull.keep_tries, fix.pull, fix.tried[0] + 1, fix.pull["sha"])
    _fixing[run_id] = fix
    try:
        await turns.start_turn(
            turn, _request(run_id, zone), subject, level = access.CHAT, timezone = zone, marks = {"auto": "checks"}
        )
    except (turns.TurnRefused, HTTPException) as refused:
        _fixing.pop(run_id, None)
        logger.info("pull_requests.not_fixed", error = type(refused).__name__)
        # Nothing was said in the chat, so it can be asked again when a model is there.
        if await asyncio.to_thread(studio_db.get_chat_message, fix.thread_id, message_id) is None:
            await asyncio.to_thread(project_pull.keep_tries, fix.pull, *fix.tried)


def _whose(thread_id: str) -> tuple[str, str]:
    """Who last asked something in this chat, and in which time zone."""
    from storage import chat_generation_runs_db as runs
    from utils.current_date_prompt_settings import CURRENT_DATE_TIMEZONE_HEADER

    conn = runs._connect()
    try:
        row = conn.execute(
            "SELECT id, owner_subject FROM chat_generation_runs WHERE thread_id = ? ORDER BY created_at DESC LIMIT 1",
            (thread_id,),
        ).fetchone()
    finally:
        conn.close()
    if row is None:
        return OWNER.username, "UTC"
    asked = (runs.get_window_run(row["id"]) or {}).get("requestPayload") or {}
    return row["owner_subject"], (asked.get(runs.TIMEZONE_HEADERS_FIELD) or {}).get(CURRENT_DATE_TIMEZONE_HEADER) or "UTC"


def _request(run_id: str, zone: str) -> Any:
    from core.scheduled_tasks.scheduler import _producer_request

    return _producer_request(_app, run_id, threading.Event(), zone)


async def _send(fix: _Fix, run: dict) -> None:
    try:
        paths = await asyncio.to_thread(_its_files, fix, run)
        words = await _words(fix.thread_id, fix.root, paths) if paths else ""
        await asyncio.to_thread(_commit_and_push, fix, paths, words or "Fix the failing checks")
    except _REFUSED as error:
        # Its changes stay in the folder, where the chat shows them.
        logger.info("pull_requests.fix_not_sent", error = type(error).__name__, code = getattr(error, "code", None))


def _its_files(fix: _Fix, run: dict) -> list[str]:
    """What the turn changed. Of the files that are new, only those it wrote itself: running the checks may leave
    others behind that belong in no commit."""
    from storage import studio_db

    changed, unknown = project_git.differing(fix.root)
    message = studio_db.get_chat_message(fix.thread_id, run["assistantMessageId"]) or {}
    written = {
        str((part.get("args") or {}).get("path") or "").replace("\\", "/").removeprefix("./")
        for part in message.get("content") or []
        if isinstance(part, dict) and part.get("toolName") == "edit_file"
    }
    base = fix.root.replace("\\", "/").rstrip("/") + "/"
    written = {path[len(base) :] if path.lower().startswith(base.lower()) else path for path in written}
    return [path for path in (*changed, *sorted(unknown & written)) if path not in fix.strangers]


async def _words(thread_id: str, root: str, paths: list[str]) -> str:
    """What the chat's model says these changes are, or nothing when it can't be asked."""
    if not paths:
        return ""
    from core.linked_devices import short, turns
    from routes.inference import _connection_model_ref
    from storage import studio_db

    thread = await asyncio.to_thread(studio_db.get_chat_thread, thread_id) or {}
    model = thread.get("modelId") if _connection_model_ref(thread.get("modelId") or "") else None
    diff = await asyncio.to_thread(project_git.draft, root, paths)
    subject, zone = await asyncio.to_thread(_whose, thread_id)
    asked = f"<diff>\n{diff}\n</diff>\n\n{short.COMMIT_ASK}"
    try:
        reply = await short.ask(model, short.COMMIT, asked, 400, _request(uuid.uuid4().hex, zone), subject)
    except turns.TurnRefused:
        reply = ""
    return short.commit_words(reply)


def _commit_and_push(fix: _Fix, paths: list[str], words: str) -> None:
    # Merged or closed in the meantime: then nobody is waiting for it.
    from core.inference.github_tool import name_author

    pull = project_pull.refresh(fix.thread_id, fix.pull, 0)
    if pull["state"] not in project_pull.LIVE:
        return
    with _writing(fix.root) as repo:
        state = project_git.state(fix.root)
        if not _is_checked_out(state, pull, state["head"]):
            raise GitRefused("changed")
        if paths:
            name_author(repo)
            project_git.commit(repo, words, paths, state["head"])
            state = project_git.state(fix.root)
        if not state["ahead"]:
            return
        project_git.push(repo, state["branch"], state["head"], state["remoteUrl"])
    project_pull.refresh(fix.thread_id, fix.pull, 0)
