# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Going back to an earlier message from a phone. The phone takes the chat back by itself, and its next message
starts from there; here is only what that means for the files the chat has changed since."""

from __future__ import annotations

from typing import Optional

from core.linked_devices.turns import TurnRefused

_NAMED = 12


def turns_since(thread_id: str, message_id: str) -> list[str]:
    """The person's messages from this one on, in the chat as it is shown."""
    from core.scheduled_tasks.scheduler import _shown_branch
    from storage import studio_db

    asked = [m["id"] for m in _shown_branch(studio_db.list_chat_messages(thread_id)) if m.get("role") == "user"]
    if message_id not in asked:
        raise TurnRefused("no_message", "This message no longer exists.", 404)
    return asked[asked.index(message_id) :]


def note(report: dict, *, kept: bool) -> Optional[str]:
    """What the model has to know about files that are not as the chat it reads left them.
    The interface says it in the same words: rewind-note.ts."""
    changed = [*report["restored"], *report["deleted"], *report["recreated"]]
    stuck = [*report["conflicts"], *report["untracked"]]
    still = [*changed, *stuck] if kept else stuck
    if not still:
        return None
    more = f" and {len(still) - _NAMED} more" if len(still) > _NAMED else ""
    files = "The files it changed were kept" if kept else "Its file changes were undone, except in these files"
    return (
        "[Note from the app, not from the user] The user went back to this point of the chat, and what came after it "
        f"was removed. {files}: {', '.join(still[:_NAMED])}{more}. Look at them before you change them: some of the "
        "work may already be there."
    )


def told(report: dict, *, kept: bool) -> dict:
    return {
        "files": [*report["restored"], *report["recreated"], *report["deleted"]],
        "stuck": [*report["conflicts"], *report["untracked"]],
        "undoTurn": report["undo_turn_id"],
        "note": note(report, kept = kept),
    }
