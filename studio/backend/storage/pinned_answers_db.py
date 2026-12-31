# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Answers somebody pinned, by the message that asked for them. Kept here, so a phone and every window show the same."""

from __future__ import annotations

import time
from collections import Counter
from collections.abc import Iterable

from storage import studio_db

MOST = 200
# Counts up with every change, for screens that follow a chat.
_changes: Counter[str] = Counter()


def revision(thread_id: str) -> int:
    return _changes[thread_id]


def _ids(conn, thread_id: str) -> list[str]:
    # A message that was deleted takes its pin along. The order is the chat's, not the order of pinning.
    rows = conn.execute(
        "SELECT p.message_id FROM pinned_answers p JOIN chat_messages m ON m.id = p.message_id "
        "AND m.thread_id = p.thread_id WHERE p.thread_id = ? ORDER BY m.created_at, m.id",
        (thread_id,),
    )
    return [row["message_id"] for row in rows]


def pinned(thread_id: str) -> list[str]:
    conn = studio_db.get_connection()
    try:
        return _ids(conn, thread_id)
    finally:
        conn.close()


def pin(thread_id: str, message_ids: Iterable[str], on: bool) -> list[str]:
    """Pins or unpins, and says what is pinned then."""
    pairs = [(thread_id, message_id) for message_id in dict.fromkeys(message_ids)]
    conn = studio_db.get_connection()
    try:
        if on:
            now = int(time.time() * 1000)
            conn.executemany(
                "INSERT OR IGNORE INTO pinned_answers (thread_id, message_id, created_at) VALUES (?, ?, ?)",
                [(*pair, now) for pair in pairs],
            )
        else:
            conn.executemany("DELETE FROM pinned_answers WHERE thread_id = ? AND message_id = ?", pairs)
        conn.commit()
        _changes[thread_id] += 1
        return _ids(conn, thread_id)
    finally:
        conn.close()
