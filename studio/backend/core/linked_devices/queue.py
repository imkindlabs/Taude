# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Messages a phone sent while the model was still working. They wait here, on the computer, so they go
out even when the phone is asleep in a pocket.

The next one starts when the answer before it is done. When that answer was stopped or failed, the rest
is held until someone says to send it: the next message was written for an answer that never came. A
restart of the app holds everything for the same reason."""

from __future__ import annotations

import asyncio
import json
import sqlite3
import threading
import time
from pathlib import Path
from typing import Any, Optional

from core.linked_devices import turns
from loggers import get_logger
from storage.studio_db import connect_studio_db
from utils.paths import ensure_dir, studio_db_path

logger = get_logger(__name__)

MOST = 30
_LOOK_SECONDS = 0.5
_TEXT_CHARS = 400

_lock = threading.RLock()
_ready: set[Path] = set()
_pumps: dict[str, asyncio.Task] = {}
# Counts every change of a chat's queue, so a screen that follows the chat knows to look again.
_revisions: dict[str, int] = {}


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
                CREATE TABLE IF NOT EXISTS linked_queue (
                    id TEXT PRIMARY KEY,
                    thread_id TEXT NOT NULL,
                    place INTEGER NOT NULL,
                    device_id TEXT NOT NULL,
                    timezone TEXT NOT NULL,
                    body_json TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    held INTEGER NOT NULL DEFAULT 0,
                    now INTEGER NOT NULL DEFAULT 0,
                    problem TEXT
                ) WITHOUT ROWID
                """
            )
            # Written before this start of the app: nobody is waiting for them right now.
            conn.execute("UPDATE linked_queue SET held = 1, now = 0")
            conn.commit()
            _ready.add(key)
    return conn


def _changed(thread_id: str) -> None:
    with _lock:
        _revisions[thread_id] = _revisions.get(thread_id, 0) + 1


def revision(thread_id: Optional[str] = None) -> int:
    """How often this chat's queue has changed, or every queue together."""
    with _lock:
        if thread_id is None:
            return sum(_revisions.values())
        return _revisions.get(thread_id, 0)


def _rows(thread_id: str) -> list[dict]:
    conn = _connect()
    try:
        rows = conn.execute(
            "SELECT * FROM linked_queue WHERE thread_id = ? ORDER BY place", (thread_id,)
        ).fetchall()
        return [dict(row) for row in rows]
    finally:
        conn.close()


def _write(thread_id: str, *steps: tuple[str, tuple]) -> int:
    conn = _connect()
    try:
        with conn:
            count = sum(conn.execute(sql, values).rowcount for sql, values in steps)
    finally:
        conn.close()
    _changed(thread_id)
    return count


def waiting(thread_id: str) -> list[dict]:
    """The queue as a screen shows it."""
    shown = []
    for row in _rows(thread_id):
        body = json.loads(row["body_json"])
        attached = body.get("attachments") or []
        item = {
            "id": row["id"],
            "text": str(body.get("text") or "")[:_TEXT_CHARS],
            "at": row["created_at"],
            "pictures": sum(1 for a in attached if a.get("data")),
            "files": sum(1 for a in attached if not a.get("data")),
            "quotes": len(body.get("quotes") or []),
        }
        if row["held"]:
            item["held"] = True
        if row["problem"]:
            item["problem"] = row["problem"]
        shown.append(item)
    return shown


def counts() -> dict[str, int]:
    conn = _connect()
    try:
        rows = conn.execute("SELECT thread_id, count(*) FROM linked_queue GROUP BY thread_id").fetchall()
        return {row[0]: row[1] for row in rows}
    finally:
        conn.close()


def add(turn: turns.Turn, *, device_id: str, timezone: str) -> None:
    thread_id = turn.threadId or ""
    rows = _rows(thread_id)
    if any(row["id"] == turn.messageId for row in rows):
        return
    if len(rows) >= MOST:
        raise turns.TurnRefused("queue_full", f"{MOST} messages are waiting already.")
    # Checked now: a picture that cannot be read should be said while the person is looking.
    turns._saved_attachments(turn)
    _write(
        thread_id,
        (
            "INSERT INTO linked_queue (id, thread_id, place, device_id, timezone, body_json, created_at)"
            " VALUES (?, ?, ?, ?, ?, ?, ?)",
            (
                turn.messageId, thread_id, max((r["place"] for r in rows), default = 0) + 1, device_id,
                timezone, turn.model_dump_json(exclude_none = True), int(time.time() * 1000),
            ),
        ),
    )


def take(thread_id: str, item_id: str) -> Optional[dict]:
    """Out of the queue and back to the person, to change or drop it."""
    row = next((r for r in _rows(thread_id) if r["id"] == item_id), None)
    if row is None or not _write(thread_id, ("DELETE FROM linked_queue WHERE id = ?", (item_id,))):
        return None
    return json.loads(row["body_json"])


def forget(thread_id: str) -> None:
    _write(thread_id, ("DELETE FROM linked_queue WHERE thread_id = ?", (thread_id,)))


def send_now(thread_id: str, ids: Optional[list[str]]) -> bool:
    """Put these first, as one message, and let them go before the answer going on is done."""
    rows = [r for r in _rows(thread_id) if ids is None or r["id"] in ids]
    if not rows:
        return False
    bodies = [json.loads(row["body_json"]) for row in rows]
    whole = {
        **bodies[-1],
        "messageId": bodies[0]["messageId"],
        "runId": bodies[0]["runId"],
        "text": "\n\n".join(b["text"].strip() for b in bodies if (b.get("text") or "").strip()),
        "attachments": [a for b in bodies for a in b.get("attachments") or []],
        "quotes": [q for b in bodies for q in b.get("quotes") or []],
    }
    first = rows[0]
    _write(
        thread_id,
        *(("DELETE FROM linked_queue WHERE id = ?", (row["id"],)) for row in rows[1:]),
        (
            "UPDATE linked_queue SET body_json = ?, held = 0, now = 1, problem = NULL,"
            " place = (SELECT min(place) FROM linked_queue WHERE thread_id = ?) - 1 WHERE id = ?",
            (json.dumps(whole, ensure_ascii = False), thread_id, first["id"]),
        ),
        # The ones left behind go on after it, as if nothing had been held.
        ("UPDATE linked_queue SET held = 0, problem = NULL WHERE thread_id = ?", (thread_id,)),
    )
    return True


def _hold(thread_id: str, problem: Optional[str] = None) -> None:
    _write(
        thread_id,
        ("UPDATE linked_queue SET held = 1, now = 0, problem = ? WHERE thread_id = ?", (problem, thread_id)),
    )


# --- Sending ------------------------------------------------------------------------------------


def pump(thread_id: str, request: Any, subject: str) -> None:
    """Watch this chat until its queue is empty or held. Runs as the person whose request began it."""
    held = _pumps.get(thread_id)
    if held is None or held.done():
        _pumps[thread_id] = asyncio.create_task(_run(thread_id, request, subject))


async def _run(thread_id: str, request: Any, subject: str) -> None:
    from storage import chat_generation_runs_db as runs

    last: Optional[str] = None
    try:
        while True:
            seen = revision(thread_id)
            # Looked at first: whoever stops an answer to send now writes that down before stopping it.
            active = await asyncio.to_thread(runs.list_active, thread_id)
            rows = [r for r in await asyncio.to_thread(_rows, thread_id) if not r["held"]]
            if not rows:
                if revision(thread_id) != seen:
                    continue
                return
            if active:
                last = active[-1]["id"]
                await asyncio.sleep(_LOOK_SECONDS)
                continue
            first = rows[0]
            if last is not None and not first["now"]:
                ended = await asyncio.to_thread(runs.get_run_state, last)
                if ended is not None and ended["status"] in ("cancelled", "failed"):
                    await asyncio.to_thread(_hold, thread_id)
                    last = None
                    continue
            await _send(thread_id, first, request, subject)
            last = json.loads(first["body_json"])["runId"]
    except Exception:  # noqa: BLE001 - nothing may be lost: what is left stays, held
        logger.exception("The queue of a chat stopped")
        await asyncio.to_thread(_hold, thread_id, "The computer could not send this.")


async def _send(thread_id: str, row: dict, request: Any, subject: str) -> None:
    from storage import linked_devices_db as devices

    device = await asyncio.to_thread(devices.get, row["device_id"])
    if device is None or device["level"] == "watch":
        # The owner took this phone's permission away after it wrote these.
        await asyncio.to_thread(
            _write, thread_id, ("DELETE FROM linked_queue WHERE id = ?", (row["id"],))
        )
        return
    turn = turns.Turn.model_validate_json(row["body_json"])
    try:
        await turns.start_turn(
            turn, request, subject, level = device["level"], timezone = row["timezone"]
        )
    except turns.TurnRefused as refused:
        if refused.code == "busy":
            return
        if refused.code == "no_chat":
            await asyncio.to_thread(forget, thread_id)
            return
        await asyncio.to_thread(_hold, thread_id, refused.message)
        return
    await asyncio.to_thread(
        _write, thread_id, ("DELETE FROM linked_queue WHERE id = ?", (row["id"],))
    )
