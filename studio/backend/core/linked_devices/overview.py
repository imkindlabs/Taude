# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""What a phone shows live: the list of chats with where each one stands, and one open chat."""

from __future__ import annotations

import asyncio
import json
import re
import time
from functools import lru_cache, partial
from pathlib import Path
from typing import Any, AsyncIterator, Optional

from core.inference.model_ids import public_model_id
from core import project_pull
from core.linked_devices import queue, view
from core.linked_devices.folding import RunFold, fold_run, is_unsaved
from state import run_subscribers

HOME_ROWS = 300
SNIPPET_CHARS = 160
# A notification has room for more, and it is always one of the newest chats that gets one.
GLANCE_CHARS = 400
GLANCE_ROWS = 8
PAGE_MESSAGES = 60
_HOME_EVERY_SECONDS = 1.5
_THREAD_EVERY_SECONDS = 0.8
_ALIVE_EVERY_SECONDS = 15.0
_ACTIVE = "('queued','running','cancelling')"


def line(op: dict) -> bytes:
    return json.dumps(op, ensure_ascii = False, separators = (",", ":"), default = str).encode() + b"\n"


# --- Where a running chat stands ---------------------------------------------------------------


class RunWatch:
    """The folds of the runs that are going on, kept so each look only reads new events."""

    def __init__(self) -> None:
        self._folds: dict[str, RunFold] = {}

    def read(self, run_id: str) -> RunFold:
        from storage import chat_generation_runs_db as runs

        fold = self._folds.setdefault(run_id, RunFold())
        while events := runs.list_events(run_id, fold.seq):
            for event in events:
                fold.feed(event)
        return fold

    def seen(self, run_id: str) -> int:
        fold = self._folds.get(run_id)
        return fold.seq if fold is not None else 0

    def keep(self, run_ids: set[str]) -> None:
        for gone in set(self._folds) - run_ids:
            del self._folds[gone]


def _pending_ask(fold: RunFold) -> Optional[dict]:
    from state.tool_approvals import tool_decision_is_pending

    for part in reversed(fold.parts):
        approval = part.get("toolApprovalId") if part.get("type") == "tool-call" else None
        if approval and part.get("result") is None and tool_decision_is_pending(approval):
            return part
    return None


def _doing(fold: RunFold) -> str:
    """One line for the list: the step going on, or the last words written."""
    for part in reversed(fold.parts):
        if part.get("type") == "tool-call":
            if part.get("result") is None:
                return step_line(part)
            break
    words = (fold.text or fold.reasoning).strip().splitlines()
    return without_marks(words[-1][-SNIPPET_CHARS:]) if words else fold.status


def step_line(part: dict) -> str:
    args = part.get("args") if isinstance(part.get("args"), dict) else {}
    for key in ("description", "command", "path", "file_path", "query", "url", "code"):
        if isinstance(args.get(key), str) and args[key].strip():
            return f"{part.get('toolName')}: {args[key].strip().splitlines()[0][:SNIPPET_CHARS]}"
    return str(part.get("toolName") or "")


def active_runs() -> list[dict]:
    from storage import chat_generation_runs_db as runs

    conn = runs._connect()
    try:
        rows = conn.execute(
            "SELECT id, thread_id, assistant_message_id, status FROM chat_generation_runs "
            f"WHERE status IN {_ACTIVE} ORDER BY created_at, id"
        ).fetchall()
        return [dict(row) for row in rows]
    finally:
        conn.close()


def standing() -> dict[str, str]:
    """The chats the model is at work in: "approval" where it waits for an answer, else "working".
    Every open window asks every few seconds, so a run is only read while some question is open."""
    from state.tool_approvals import any_decision_is_pending

    active = active_runs()
    asking = bool(active) and any_decision_is_pending()
    return {
        run["thread_id"]: "approval" if asking and _asks(run["id"]) else "working" for run in active
    }


def _asks(run_id: str) -> bool:
    from state.tool_approvals import tool_decision_is_pending
    from storage import chat_generation_runs_db as runs

    conn = runs._connect()
    try:
        rows = conn.execute(
            "SELECT payload_json FROM chat_generation_events WHERE run_id = ? "
            "AND payload_json LIKE '%awaiting_confirmation%' ORDER BY seq DESC LIMIT 16",
            (run_id,),
        ).fetchall()
    finally:
        conn.close()
    return any(
        tool_decision_is_pending(json.loads(row["payload_json"]).get("approval_id")) for row in rows
    )


# --- The list ----------------------------------------------------------------------------------


@lru_cache(maxsize = 512)
def _words_of_run(run_id: str, long: bool) -> str:
    """Of a finished reply that only its run holds: no window was open to save it with the chat."""
    return _plain(json.dumps(fold_run(run_id).content()), long)


def _last_words(thread_ids: list[str], going: set[str]) -> dict[str, dict]:
    """The newest message of each chat, read in one query. *going* are the runs that are not over."""
    from storage import studio_db

    out: dict[str, dict] = {}
    if not thread_ids:
        return out
    newest = set(thread_ids[:GLANCE_ROWS])
    conn = studio_db.get_connection()
    try:
        for start in range(0, len(thread_ids), 400):
            ids = thread_ids[start : start + 400]
            marks = ",".join("?" for _ in ids)
            rows = conn.execute(
                "SELECT thread_id, role, content_json, metadata_json, max(created_at) AS at "
                f"FROM chat_messages WHERE thread_id IN ({marks}) GROUP BY thread_id",
                ids,
            ).fetchall()
            for row in rows:
                long = row["thread_id"] in newest
                text = _plain(row["content_json"], long)
                run_id = None if text else is_unsaved({"metadata": json.loads(row["metadata_json"] or "{}")})
                out[row["thread_id"]] = {
                    "role": row["role"],
                    "text": _words_of_run(run_id, long) if run_id and run_id not in going else text,
                    "failed": '"generationStatus": "failed"' in (row["metadata_json"] or ""),
                    "stopped": '"incomplete": {"reason": "cancelled"}' in (row["metadata_json"] or ""),
                }
    finally:
        conn.close()
    return out


_MARKS = (
    # A table's ruler, then its bars; fences; what starts a heading, a list or a quote; stars and ticks.
    (re.compile(r"(?m)^[ \t]*\|?[ \t]*:?-{2,}:?[ \t]*(\|[ \t]*:?-{2,}:?[ \t]*)*\|?[ \t]*$"), ""),
    (re.compile(r"(?m)^[ \t]*\|(.*)\|[ \t]*$"), lambda row: " · ".join(cell.strip() for cell in row[1].split("|"))),
    (re.compile(r"(?m)^[ \t]*(```|~~~).*$"), ""),
    (re.compile(r"(?m)^[ \t]*(#{1,6}[ \t]+|>[ \t]?|[-*+][ \t]+(\[[ xX]\][ \t]+)?)"), ""),
    (re.compile(r"\*\*|`"), ""),
)


def without_marks(text: str) -> str:
    """Markdown as one line of words, for a place too small to draw it."""
    for mark, instead in _MARKS:
        text = mark.sub(instead, text)
    return " ".join(text.split())


def glance(text: str) -> str:
    """What a notification shows of a response: its beginning and the question at its end, which is what gets a reply."""
    words = without_marks(text[: 8 * GLANCE_CHARS])
    if len(words) <= GLANCE_CHARS and len(text) <= 8 * GLANCE_CHARS:
        return words
    last = re.split(r"(?<=[.!?])\s+", without_marks(text[-GLANCE_CHARS:]))[-1]
    end = f" … {last}" if last.endswith(("?", "？", "؟")) and len(last) <= GLANCE_CHARS // 2 else "…"
    return words[: GLANCE_CHARS - len(end)].rpartition(" ")[0].rstrip(" ,;:.") + end


def _plain(content_json: Optional[str], long: bool = False) -> str:
    try:
        content = json.loads(content_json or "[]")
    except ValueError:
        return ""
    texts = [content] if isinstance(content, str) else [
        str(part.get("text") or "")
        for part in content
        if isinstance(part, dict) and part.get("type") == "text"
    ]
    last = next((t.strip() for t in reversed(texts) if t.strip()), "")
    if long:
        return glance(last)
    return without_marks(last[: 8 * SNIPPET_CHARS])[:SNIPPET_CHARS]


def branch_of(folder: Optional[str]) -> Optional[str]:
    return standing_of(folder)[0]


def standing_of(folder: Optional[str]) -> tuple[Optional[str], Optional[str]]:
    """The branch a folder is on and its last commit, from git's own small files: this is asked often, so git is not
    started. No commit is told of one that git has put away in a larger file: the next one is in a small one again."""
    if not folder:
        return None, None
    try:
        place = Path(folder) / ".git"
        if place.is_file():
            # A worktree's folder only says where its state is kept.
            place = (place.parent / place.read_text(encoding = "utf-8").partition("gitdir:")[2].strip()).resolve()
        head = (place / "HEAD").read_text(encoding = "utf-8").strip()
    except (OSError, UnicodeDecodeError):
        return None, None
    name = head.partition("ref: refs/heads/")[2]
    if not name:
        return None, None
    try:
        shared = place / "commondir"
        if shared.is_file():
            place = place / shared.read_text(encoding = "utf-8").strip()
        return name, (place / "refs" / "heads" / name).read_text(encoding = "utf-8").strip()[:12] or None
    except (OSError, UnicodeDecodeError):
        return name, None


def home(watch: RunWatch, *, archived: bool = False) -> dict:
    from storage import studio_db

    threads = [t for t in studio_db.list_chat_threads() if bool(t.get("archived")) == archived]
    threads = threads[:HOME_ROWS]
    projects = studio_db.list_chat_projects()
    code = {p["id"] for p in projects if p["side"] == "code"}
    pinned = set(studio_db.get_chat_pins() or [])
    running = {run["thread_id"]: run for run in active_runs()}
    words = _last_words([t["id"] for t in threads], {run["id"] for run in running.values()})
    waiting = queue.counts()
    pulls = project_pull.kept()
    watch.keep({run["id"] for run in running.values()})
    rows = []
    for thread in threads:
        last = words.get(thread["id"], {})
        row = {
            "id": thread["id"],
            "title": thread.get("title") or "New chat",
            "at": int(thread.get("updatedAt") or thread.get("createdAt") or 0),
            "model": public_model_id(thread.get("modelId")) or "",
            "state": "failed" if last.get("failed") else "idle",
            "line": last.get("text") or "",
        }
        if thread.get("projectId"):
            row["project"] = thread["projectId"]
            row["code"] = thread["projectId"] in code
        if thread["id"] in pinned:
            row["pinned"] = True
        if last.get("stopped"):
            row["stopped"] = True
        if thread.get("scheduledTaskId"):
            row["task"] = True
        if thread["id"] in waiting:
            row["waiting"] = waiting[thread["id"]]
        pull = pulls.get(thread["id"])
        if pull is not None:
            row["pull"] = {
                key: value
                for key, value in project_pull.public(pull).items()
                if key in ("number", "state", "added", "removed", "checks", "conflicts")
            }
        run = running.get(thread["id"])
        if run is not None:
            fold = watch.read(run["id"])
            ask = _pending_ask(fold)
            row["run"] = run["id"]
            row["state"] = "ask" if ask else "work"
            row["line"] = step_line(ask) if ask else _doing(fold)
            if ask:
                args, cut = view._args(ask)
                row["ask"] = {
                    "id": ask["toolApprovalId"],
                    "tool": ask.get("toolName"),
                    "args": args,
                    # Where the whole of it is, for a question too long for the list.
                    "message": run["assistant_message_id"],
                    "step": str(ask.get("toolCallId") or ""),
                }
                if cut:
                    row["ask"]["cut"] = True
                if isinstance(ask.get("sandboxPaths"), dict):
                    row["ask"]["paths"] = ask["sandboxPaths"]
        rows.append(row)
    return {
        "threads": rows,
        "projects": [
            {
                "id": p["id"],
                "name": p["name"],
                "code": p["id"] in code,
                "folder": p.get("workingFolderDisplay") or p.get("workingFolder"),
                **dict(zip(("branch", "tip"), standing_of(p.get("workingFolder")))),
                "sends": bool(p.get("sendsWork")),
                "at": int(p.get("lastActivityAt") or p.get("updatedAt") or 0),
            }
            for p in projects
        ],
    }


def _home_ops(before: Optional[dict], after: dict) -> list[dict]:
    if before is None:
        return [{"op": "home", **after}]
    ops: list[dict] = []
    if before["projects"] != after["projects"]:
        ops.append({"op": "projects", "projects": after["projects"]})
    old = {row["id"]: row for row in before["threads"]}
    new = {row["id"]: row for row in after["threads"]}
    ops += [{"op": "row", "row": row} for key, row in new.items() if old.get(key) != row]
    ops += [{"op": "gone", "id": key} for key in old if key not in new]
    return ops


async def _off_loop(work: Any, *args: Any) -> Any:
    return await asyncio.to_thread(work, *args)


def _loaded_model() -> Optional[dict]:
    from core.linked_devices import turns

    return turns.running_model()


def _clipboard_now() -> dict:
    """Whether it is shared, and another mark after each copying where the system counts that."""
    from core.linked_devices import clipboard, link

    on = link.saved()["clipboard"]
    return {"on": on, "mark": clipboard.mark() if on else None}


async def follow_home(
    device_id: str, beat: float = _ALIVE_EVERY_SECONDS, *, clipboard: bool = False
) -> AsyncIterator[bytes]:
    """The list, then only what changes. A phone that listens here counts as someone watching the
    runs, so a question waits for its owner's answer instead of running out of time.
    When nothing happens for ``beat`` seconds it says that it is still there.
    With ``clipboard`` it also says when something new was copied here, but never what."""
    from storage import studio_db

    watch = RunWatch()
    follower = f"device:{device_id}:{run_subscribers.new_follower_token()}"
    before: Optional[dict] = None
    seen: Any = None
    # Nothing is loaded and nothing was said yet are two different things.
    not_said = object()
    model: Any = not_said
    copied: Any = None
    spoke = time.monotonic()
    followed: set[str] = set()
    working: dict[str, str] = {}
    asking: Optional[asyncio.Task] = None
    try:
        while True:
            revision = (await _off_loop(studio_db.get_chat_history_revisions, []))[0]
            runs = await _off_loop(active_runs)
            for run in runs:
                run_subscribers.mark_subscriber_seen(run["id"], follower, "owner")
                followed.add(run["id"])
            going = {run["id"]: run["thread_id"] for run in runs}
            for run_id in set(working) - set(going):
                await _off_loop(project_pull.notice, working[run_id])
            working = going
            if asking is None or asking.done():
                # GitHub may be slow to answer; the list does not wait for it.
                asking = asyncio.create_task(asyncio.to_thread(project_pull.refresh_live))
            now = (revision, queue.revision(), project_pull.revision(), tuple((run["id"], run["status"]) for run in runs))
            if before is None or runs or now != seen:
                after = await _off_loop(home, watch)
                ops = _home_ops(before, after)
                before, seen = after, now
                for op in ops:
                    spoke = time.monotonic()
                    yield line(op)
            running = await _off_loop(_loaded_model)
            if model is not_said or running != model:
                model = running
                spoke = time.monotonic()
                yield line({"op": "model", "model": model})
            if clipboard and (now_copied := await _off_loop(_clipboard_now)) != copied:
                copied = now_copied
                spoke = time.monotonic()
                yield line({"op": "clipboard", **copied})
            if time.monotonic() - spoke >= beat:
                spoke = time.monotonic()
                yield line({"op": "alive"})
            await asyncio.sleep(_HOME_EVERY_SECONDS)
    finally:
        for run_id in followed:
            run_subscribers.subscriber_departed(run_id, follower, "owner")


# --- One chat ----------------------------------------------------------------------------------


def running_behind(thread_id: str) -> int:
    """How many commands of this chat still run although its answer went on without them."""
    from core.inference.tool_tasks import thread_tasks

    return sum(task.running() for task in thread_tasks(thread_id))


def thread_head(thread: dict, project: Optional[dict]) -> dict:
    from storage import pinned_answers_db

    settings = thread.get("settings") if isinstance(thread.get("settings"), dict) else {}
    head = {
        "id": thread["id"],
        "title": thread.get("title") or "New chat",
        "model": public_model_id(thread.get("modelId")) or "",
        "at": int(thread.get("updatedAt") or thread.get("createdAt") or 0),
        "archived": bool(thread.get("archived")),
        "effort": settings.get("reasoningEffort"),
        "thinking": settings.get("reasoningEnabled"),
        "mode": settings.get("permissionMode"),
        "full": settings.get("fullAccess") is True,
        "search": settings.get("toolsEnabled"),
        "files": settings.get("codeToolsEnabled"),
        # Which connected apps it uses; not said when the chat goes by what is usual on the computer.
        "connectors": (
            (settings.get("mcpChatServerIds") if settings["mcpEnabledForChat"] else [])
            if isinstance(settings.get("mcpEnabledForChat"), bool)
            else None
        ),
        "background": running_behind(thread["id"]) or None,
        # Pinned answers, by the message that asked for them.
        "pins": pinned_answers_db.pinned(thread["id"]) or None,
    }
    if project:
        head["project"] = {
            "id": project["id"],
            "name": project["name"],
            "code": project["side"] == "code",
            "folder": bool(project.get("workingFolder")),
            "branch": branch_of(project.get("workingFolder")),
        }
    return {key: value for key, value in head.items() if value is not None}


@lru_cache(maxsize = 200)
def _why_failed(run_id: str) -> Optional[str]:
    """What a finished run wrote down about its end, for replies from before the message said it too."""
    from storage import chat_generation_runs_db as runs

    run = runs.get_run(run_id)
    if run is None:
        return None
    return runs.CLOSED_WHILE_WRITING if run.get("finishReason") == "interrupted" else run.get("error")


def thread_views(thread_id: str, watch: RunWatch) -> tuple[list[dict], Optional[dict]]:
    """The branch on screen, oldest first, and the run still writing to it."""
    from core.scheduled_tasks.scheduler import _shown_branch
    from storage import chat_generation_runs_db as runs
    from storage import studio_db

    branch = _shown_branch(studio_db.list_chat_messages(thread_id))
    active = next(iter(runs.list_active(thread_id)), None)
    watch.keep({active["id"]} if active else set())
    out = []
    for message in branch:
        run_id = is_unsaved(message)
        running = active is not None and message["id"] == active["assistantMessageId"]
        if running:
            fold: Optional[RunFold] = watch.read(active["id"])
        else:
            fold = fold_run(run_id) if run_id else None
        if fold is not None:
            message = {**message, "content": fold.content() or message.get("content")}
        shown = view.message_view(message, fold = fold, running = running)
        if shown.get("failed") and "error" not in shown.get("info", {}):
            saved = message.get("metadata") or {}
            of = saved.get("generationRunId")
            why = saved.get("generationError") or (_why_failed(of) if isinstance(of, str) else None)
            if why:
                shown["info"] = {**shown.get("info", {}), "error": why[:600]}
        if running:
            # What a phone names to stop it.
            shown["run"] = active["id"]
        out.append(shown)
    return out, active


def page(messages: list[dict], before_id: Optional[str]) -> tuple[list[dict], bool]:
    """The newest page, or the one that ends just before ``before_id``; and whether more is above."""
    end = len(messages)
    if before_id is not None:
        end = next((i for i, m in enumerate(messages) if m["id"] == before_id), 0)
    start = max(0, end - PAGE_MESSAGES)
    return messages[start:end], start > 0


async def follow_thread(
    thread_id: str, device_id: str, beat: float = _ALIVE_EVERY_SECONDS
) -> AsyncIterator[bytes]:
    """The chat as it stands, then the smallest changes to it, whichever screen makes them."""
    from storage import chat_generation_runs_db as runs
    from storage import pinned_answers_db, studio_db

    loop = asyncio.get_running_loop()
    follower = f"device:{device_id}:{run_subscribers.new_follower_token()}"
    watch = RunWatch()
    shown: dict[str, dict] = {}
    order: list[str] = []
    head: Optional[dict] = None
    seen: Any = None
    spoke = time.monotonic()
    run: Optional[dict] = None
    queued: list[dict] = []
    queued_at = -1
    first = True
    try:
        while True:
            revision = (await _off_loop(studio_db.get_chat_history_revisions, [thread_id]))[1]
            running = await _off_loop(runs.list_active, thread_id)
            now = (
                revision.get(thread_id),
                tuple((r["id"], r["status"]) for r in running),
                running_behind(thread_id),
                pinned_answers_db.revision(thread_id),
            )
            asked = queue.revision(thread_id)
            if asked != queued_at:
                queued_at = asked
                queued = await _off_loop(queue.waiting, thread_id)
                if not first:
                    spoke = time.monotonic()
                    yield line({"op": "queue", "queue": queued})
            if first or running or now != seen:
                thread = await _off_loop(studio_db.get_chat_thread, thread_id)
                if thread is None:
                    yield line({"op": "deleted"})
                    return
                project = (
                    await _off_loop(studio_db.get_chat_project, thread["projectId"])
                    if thread.get("projectId")
                    else None
                )
                messages, run = await _off_loop(thread_views, thread_id, watch)
                new_head = thread_head(thread, project)
                if first:
                    messages, more = page(messages, None)
                    yield line(
                        {"op": "thread", "thread": new_head, "messages": messages, "more": more,
                         "run": run["id"] if run else None, "queue": queued}
                    )
                else:
                    known_from = order[0] if order else None
                    ids = [m["id"] for m in messages]
                    if known_from in ids:
                        messages = messages[ids.index(known_from) :]
                    ids = [m["id"] for m in messages]
                    if new_head != head:
                        yield line({"op": "head", "thread": new_head})
                    for message in messages:
                        old = shown.get(message["id"])
                        ops = (
                            [{"op": "message", "message": message}]
                            if old is None
                            else view.changes(old, message)
                        )
                        for op in ops:
                            spoke = time.monotonic()
                            yield line(op)
                    if ids != order:
                        yield line({"op": "order", "ids": ids})
                shown = {m["id"]: m for m in messages}
                order = [m["id"] for m in messages]
                head, seen, first = new_head, now, False
            if run is not None:
                run_subscribers.mark_subscriber_seen(run["id"], follower, "owner")
                # Wakes on the next event, so words arrive as they are written.
                cursor = watch.seen(run["id"])
                await loop.run_in_executor(
                    None, partial(runs.wait_for_events, run["id"], cursor, _THREAD_EVERY_SECONDS)
                )
                # A little apart, so a fast model does not become a message per word.
                await asyncio.sleep(0.05)
            else:
                await asyncio.sleep(_THREAD_EVERY_SECONDS)
            if time.monotonic() - spoke >= beat:
                spoke = time.monotonic()
                yield line({"op": "alive"})
    finally:
        if run is not None:
            run_subscribers.subscriber_departed(run["id"], follower, "owner")
