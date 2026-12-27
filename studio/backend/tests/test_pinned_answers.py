# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""An answer pinned in a window is pinned on the phone, and the other way round."""

import pytest
from fastapi import HTTPException

from core.linked_devices import access, overview
from routes import chat_history, linked_devices
from storage import pinned_answers_db as pins
from storage import studio_db


@pytest.fixture
def chat(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    studio_db.upsert_chat_thread({"id": "t", "title": "T", "modelType": "base", "createdAt": 1, "updatedAt": 1})
    for at in (1, 2, 3):
        studio_db.upsert_chat_message({
            "id": f"u{at}", "threadId": "t", "parentId": None, "role": "user", "createdAt": at,
            "content": [{"type": "text", "text": "Hi"}],
        })


def _head():
    return overview.thread_head(studio_db.get_chat_thread("t"), None)


def test_both_sides_change_the_same_pins(chat):
    window = lambda ids, on: chat_history.put_pinned_answers(
        "t", chat_history.PinAnswersRequest(ids = ids, pinned = on), "unsloth"
    ).ids
    phone = lambda message, on: linked_devices.pin_answer(
        "t", linked_devices.PinRequest(messageId = message, pinned = on), {"level": "chat"}
    )["pins"]
    assert "pins" not in _head()
    before = pins.revision("t")
    assert window(["u3", "u1", "u3"], True) == ["u1", "u3"]
    assert phone("u2", True) == ["u1", "u2", "u3"] == _head()["pins"]
    assert phone("u3", False) == ["u1", "u2"] == chat_history.get_pinned_answers("t", "unsloth").ids
    assert pins.revision("t") == before + 3


def test_a_pin_goes_with_its_message_and_its_chat(chat):
    pins.pin("t", ["u1", "gone"], True)
    assert pins.pinned("t") == ["u1"]
    studio_db.delete_chat_threads(["t"])
    assert pins.pinned("t") == []
    with pytest.raises(HTTPException):
        chat_history.put_pinned_answers("t", chat_history.PinAnswersRequest(ids = ["u1"], pinned = True), "unsloth")


def test_a_phone_that_only_watches_pins_nothing():
    assert access.may("chat", "PUT", "/api/linked/threads/t/pins")
    assert not access.may("watch", "PUT", "/api/linked/threads/t/pins")
