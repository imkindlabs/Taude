# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Writes a finished reply into its chat when no window did.

A reply grows as events of its run, and the window that shows it saves it. A chat used from a phone, or
one whose window was closed, has no such window: until somebody opens it on the computer its reply is an
empty row, and searches, exports and the library find nothing. So the server writes the words itself. It
marks the row ``generationFilled``, and a window that opens the chat later still replays the whole run, as
it always did, and saves everything else it knows about it."""

from __future__ import annotations

import json
import threading

from loggers import get_logger

logger = get_logger(__name__)

FILLED = "generationFilled"
# A window that follows the run saves it within moments of its end.
GRACE_SECONDS = 6.0
_ENDED = "('completed','failed','cancelled')"


def _words(run_id: str) -> list[dict]:
    from core.linked_devices.folding import fold_run

    # What only means something while a step runs is not part of the reply.
    return [
        {key: value for key, value in part.items() if key not in ("live", "toolApprovalId")}
        for part in fold_run(run_id).content()
    ]


def fill(run_id: str) -> bool:
    """Whether the reply of this ended run was still empty and has its words now."""
    from storage import studio_db

    content = _words(run_id)
    if not content:
        return False
    conn = studio_db.get_connection()
    try:
        conn.execute("BEGIN IMMEDIATE")
        row = conn.execute(
            "SELECT m.id, m.metadata_json FROM chat_generation_runs r "
            "JOIN chat_messages m ON m.id = r.assistant_message_id "
            f"WHERE r.id = ? AND r.status IN {_ENDED} AND m.content_json = '[]'",
            (run_id,),
        ).fetchone()
        metadata = json.loads(row["metadata_json"] or "{}") if row is not None else None
        if (
            not isinstance(metadata, dict)
            or metadata.get("generationRunId") != run_id
            or metadata.get("generationSettled") is True
        ):
            conn.rollback()
            return False
        conn.execute(
            "UPDATE chat_messages SET content_json = ?, metadata_json = ? WHERE id = ?",
            (
                json.dumps(content, ensure_ascii = False),
                json.dumps({**metadata, FILLED: True}, ensure_ascii = False),
                row["id"],
            ),
        )
        conn.commit()
        return True
    except BaseException:
        conn.rollback()
        raise
    finally:
        conn.close()


def fill_all() -> int:
    """Every ended run whose reply is still empty: after a crash, or from before this existed."""
    from storage import studio_db

    conn = studio_db.get_connection()
    try:
        runs = [
            row["id"]
            for row in conn.execute(
                "SELECT r.id FROM chat_generation_runs r "
                "JOIN chat_messages m ON m.id = r.assistant_message_id "
                f"WHERE r.status IN {_ENDED} AND m.content_json = '[]' ORDER BY r.created_at DESC"
            )
        ]
    finally:
        conn.close()
    return sum(_quietly(run_id) for run_id in runs)


def _quietly(run_id: str) -> bool:
    try:
        return fill(run_id)
    except Exception as exc:  # noqa: BLE001 - the words are safe in the run; the next start tries again
        logger.warning("A finished reply could not be written into its chat: %s", exc)
        return False


def fill_later(run_id: str) -> None:
    """Called where a run ends, in the context of the account it belongs to."""
    import contextvars

    timer = threading.Timer(GRACE_SECONDS, contextvars.copy_context().run, (_quietly, run_id))
    timer.daemon = True
    timer.start()
