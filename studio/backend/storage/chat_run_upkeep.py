# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Keeps what a finished answer leaves behind small.

Every answer is a run. While it is written, the run holds the whole request, which is a copy of the chat
so far, and each piece of the reply as an event, so that a window can come and go. Afterwards the chat
itself holds the answer. Kept for ever, the copies would add up to the square of a chat's length: a chat
used without a break for three days would take gigabytes, and what was deleted from it would live on.

So the messages of a request go as soon as its answer has ended, and the events once a window has saved
the answer and an hour has passed, in which another window or a phone may still be reading along. An
answer that nobody has saved yet keeps its events, because they are all there is of it."""

from __future__ import annotations

import asyncio
import json
import sqlite3
import time

from loggers import get_logger

logger = get_logger(__name__)

KEEP_EVENTS_MS = 60 * 60 * 1000
# Not while everything else is starting, and then now and then: a chat may go on for days.
_FIRST_AFTER_S = 90.0
_EVERY_S = 60 * 60.0
_ENDED = "('completed','failed','cancelled')"
_BATCH = 50


def without_messages(request_json: str) -> str:
    """The request as it is kept once its answer has ended. A last line the answer had to continue stays:
    a window that comes late starts from it."""
    try:
        request = json.loads(request_json)
    except (TypeError, ValueError):
        return request_json
    messages = request.get("messages") if isinstance(request, dict) else None
    if not isinstance(messages, list) or not messages:
        return request_json
    last = messages[-1]
    kept = [last] if isinstance(last, dict) and last.get("role") == "assistant" else []
    if len(kept) == len(messages):
        return request_json
    # canonical_request's own encoding, which the events route splices into its frames as it is.
    return json.dumps(
        {**request, "messages": kept}, sort_keys = True, separators = (",", ":"), ensure_ascii = False
    )


def forget_messages_locked(conn: sqlite3.Connection, run_id: str) -> None:
    """Inside the transaction that ends the run."""
    row = conn.execute(
        "SELECT request_json FROM chat_generation_runs WHERE id = ?", (run_id,)
    ).fetchone()
    if row is None:
        return
    short = without_messages(row["request_json"])
    if short != row["request_json"]:
        conn.execute(
            "UPDATE chat_generation_runs SET request_json = ? WHERE id = ?", (short, run_id)
        )


def _is_saved(metadata_json: str | None, run_id: str) -> bool:
    try:
        metadata = json.loads(metadata_json or "{}")
    except ValueError:
        return False
    return (
        isinstance(metadata, dict)
        and metadata.get("generationRunId") == run_id
        and metadata.get("generationSettled") is True
    )


def _batches(items: list[str]):
    for start in range(0, len(items), _BATCH):
        yield items[start : start + _BATCH]


def _forget_old_messages(conn: sqlite3.Connection) -> int:
    """Of the answers that ended before this existed."""
    ids = [
        row["id"]
        for row in conn.execute(
            f"SELECT id FROM chat_generation_runs WHERE status IN {_ENDED} "
            "AND instr(request_json, '\"messages\":[]') = 0"
        )
    ]
    for some in _batches(ids):
        conn.execute("BEGIN IMMEDIATE")
        for run_id in some:
            forget_messages_locked(conn, run_id)
        conn.commit()
    return len(ids)


def _drop_saved_events(conn: sqlite3.Connection, before: int) -> int:
    ids = [
        row["id"]
        for row in conn.execute(
            "SELECT r.id, m.metadata_json FROM chat_generation_runs r "
            "JOIN chat_messages m ON m.id = r.assistant_message_id "
            f"WHERE r.status IN {_ENDED} AND r.completed_at < ? "
            "AND EXISTS (SELECT 1 FROM chat_generation_events e WHERE e.run_id = r.id)",
            (before,),
        )
        if _is_saved(row["metadata_json"], row["id"])
    ]
    # One at a time: a long answer has tens of thousands, and an answer being written waits for the lock.
    for run_id in ids:
        conn.execute("BEGIN IMMEDIATE")
        conn.execute("DELETE FROM chat_generation_events WHERE run_id = ?", (run_id,))
        conn.commit()
    return len(ids)


def tidy(keep_events_ms: int = KEEP_EVENTS_MS) -> int:
    """How many answers it tidied up after. Called now and then, for the account it runs in."""
    from storage import studio_db

    conn = studio_db.get_connection()
    try:
        done = _forget_old_messages(conn)
        done += _drop_saved_events(conn, int(time.time() * 1000) - keep_events_ms)
    except sqlite3.Error as exc:
        # Busy or damaged: nothing is lost by leaving it for the next time.
        logger.info("Old answers were not tidied up: %s", exc)
        return 0
    finally:
        if conn.in_transaction:
            conn.rollback()
        conn.close()
    if done:
        studio_db.reclaim_free_space()
    return done


def _tidy_every_account() -> None:
    from core.training.account_jobs import sweepable_job_accounts
    from utils.account_context import run_as

    for account in sweepable_job_accounts():
        run_as(account, tidy)


async def _run() -> None:
    wait = _FIRST_AFTER_S
    while True:
        await asyncio.sleep(wait)
        wait = _EVERY_S
        try:
            await asyncio.to_thread(_tidy_every_account)
        except Exception as exc:  # noqa: BLE001 - it only saves space; the next time tries again
            logger.warning("Tidying up after old answers failed: %s", exc)


_task: asyncio.Task | None = None


def start() -> None:
    global _task
    if _task is None or _task.done():
        _task = asyncio.create_task(_run(), name = "chat-run-upkeep")


async def stop() -> None:
    global _task
    task, _task = _task, None
    if task is None or task.done():
        return
    task.cancel()
    try:
        await task
    except asyncio.CancelledError:
        pass
