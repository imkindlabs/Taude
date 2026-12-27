# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""A message sent after a rewind on the computer keeps its note when the chat goes on from a phone."""

from core.linked_devices.turns import messages_for_model


def _said(mid, parent, role, text, metadata = None):
    return {
        "id": mid, "threadId": "t", "parentId": parent, "role": role, "createdAt": int(mid[1:]),
        "content": [{"type": "text", "text": text}], "metadata": metadata or {},
    }


def _read(metadata):
    saved = [
        _said("m1", None, "user", "fix the total", metadata),
        _said("m2", "m1", "assistant", "done"),
        _said("m3", "m2", "user", "thanks"),
    ]
    thread = {"id": "t", "title": "Cart", "modelId": "qwen", "createdAt": 1}
    out, _ = messages_for_model(thread, None, saved, "m3", sees_pictures = False, keep_thinking = False)
    return [m["content"] for m in out]


def test_the_note_of_a_rewind_stands_before_the_words():
    words = _read({"quote": {"messageId": "rewind", "text": "The files were kept: cart.py."}})
    assert words == ["The files were kept: cart.py.\n\nfix the total", "done", "thanks"]


def test_nothing_else_is_taken_for_one():
    for quote in (None, "text", {"messageId": "m9", "text": "a passage"}, {"messageId": "rewind"}):
        assert _read({"quote": quote})[0] == "fix the total"
