# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Going back to an earlier message from a phone: the files it undoes, and what goes along with the next message."""

import pytest
from fastapi import HTTPException

from core.inference import file_history, tools
from core.inference.tools import execute_tool
from core.linked_devices import access, rewind, turns, view
from routes import linked_devices as routes
from storage import linked_devices_db as devices
from storage import studio_db


@pytest.fixture
def chat(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "home"))
    devices.reset_for_tests()
    folder = tmp_path / "shop"
    folder.mkdir()
    (folder / "cart.py").write_text("total = 1\n", encoding = "utf-8")
    history = file_history.FileHistory(str(tmp_path / "file_history"))
    monkeypatch.setattr(tools, "_get_workdir", lambda session_id = None: str(folder))
    monkeypatch.setattr(file_history, "store", lambda: history)
    studio_db.upsert_chat_thread({"id": "t", "title": "T", "modelType": "base", "createdAt": 1, "updatedAt": 1})
    parent = None
    for at, (mid, role, text) in enumerate(
        [("u1", "user", "look"), ("a1", "assistant", "ok"), ("u2", "user", "fix it"), ("a2", "assistant", "done")], 1
    ):
        attached = [
            {"id": "p", "name": "seen.png", "type": "image", "content": [{"type": "image", "image": "data:image/png;base64,AA=="}]},
            {"id": "f", "name": "notes.txt", "type": "document", "content": [{"type": "text", "text": "notes"}]},
        ] if mid == "u2" else []
        studio_db.upsert_chat_message({
            "id": mid, "threadId": "t", "parentId": parent, "role": role, "createdAt": at, "attachments": attached,
            "content": [{"type": "text", "text": text}],
        })
        parent = mid
    file_history.set_turn("t", "u2")
    execute_tool("edit_file", {"path": "cart.py", "edits": [{"old_string": "1", "new_string": "2"}]}, session_id = "s")
    yield folder / "cart.py"
    file_history.set_turn(None, None)
    devices.reset_for_tests()


def _look(message, level = "full"):
    return routes.look_back("t", routes.RewindRequest(messageId = message), {"level": level}, "unsloth")


def _files(**body):
    return routes.rewind_files("t", routes.RewindFilesRequest(**body), {"level": "full"}, "unsloth")


def test_looking_changes_nothing_and_undoing_can_be_undone(chat):
    seen = _look("u1")
    assert seen["files"] == ["cart.py"] and seen["mayUndo"] and "cart.py" in seen["note"]
    assert chat.read_text(encoding = "utf-8") == "total = 2\n"

    back = _files(messageId = "u2")
    assert back["files"] == ["cart.py"] and back["note"] is None
    assert chat.read_text(encoding = "utf-8") == "total = 1\n"

    assert _files(undoTurn = back["undoTurn"])["files"] == ["cart.py"]
    assert chat.read_text(encoding = "utf-8") == "total = 2\n"


def test_only_a_phone_that_may_do_everything_changes_the_files(chat):
    assert not _look("u2", "chat")["mayUndo"]
    assert access.may("chat", "POST", "/api/linked/threads/t/rewind")
    assert not access.may("watch", "POST", "/api/linked/threads/t/rewind")
    assert not access.may("chat", "POST", "/api/linked/threads/t/rewind/files")
    assert access.may("full", "POST", "/api/linked/threads/t/rewind/files")


def test_a_message_that_is_gone_or_an_answer_is_no_place_to_go_back_to(chat):
    for wrong in ("nope", "a1"):
        with pytest.raises(HTTPException) as refused:
            _look(wrong)
        assert refused.value.status_code == 404
    with pytest.raises(HTTPException):
        _files()


def test_the_note_says_which_files_kept_their_changes():
    report = {
        "restored": [f"{n}.py" for n in range(14)], "deleted": [], "recreated": [], "conflicts": ["mine.md"], "untracked": [],
    }
    kept = rewind.note(report, kept = True)
    assert "were kept: 0.py, 1.py" in kept and "11.py and 3 more. Look at them" in kept
    assert "were undone, except in these files: mine.md. Look" in rewind.note(report, kept = False)
    assert rewind.note({**report, "conflicts": []}, kept = False) is None


def test_the_next_message_starts_there_with_the_files_but_not_the_pictures(chat):
    note = "The files it changed were kept: cart.py."
    _thread, said = turns.save_user_message(turns.Turn(
        messageId = "message-3", runId = "run-number-3", threadId = "t", text = "again", parentId = "a1", rewound = "u2", note = note,
    ))
    assert said["parentId"] == "a1"
    assert [a["name"] for a in said["attachments"]] == ["notes.txt"]
    assert view.rewind_note(said) == note
    # The note is for the model: neither phone nor computer shows it as something quoted.
    assert "quotes" not in view.message_view(said)

    _thread, edited = turns.save_user_message(turns.Turn(
        messageId = "message-4", runId = "run-number-4", threadId = "t", text = "again", parentId = "a1", replaces = "u2",
    ))
    assert [a["name"] for a in edited["attachments"]] == ["seen.png", "notes.txt"]
