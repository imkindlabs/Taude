# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A folder picked in Chat stays in Chat, and Chat makes files with it."""

import os
import sqlite3

import pytest

from routes.inference import _CHAT_FOLDER_TIP, _build_tool_action_nudge
from storage import studio_db


@pytest.fixture
def home(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "studio"))
    monkeypatch.setattr(studio_db, "_schema_ready", set())
    folder = tmp_path / "papers"
    folder.mkdir()
    info = os.stat(folder)
    return str(folder), (info.st_dev, info.st_ino)


def _project(key, folder = None, **more):
    return studio_db.upsert_chat_project(
        {"id": key, "name": key, "createdAt": 1, "updatedAt": 1, **more}, working_folder = folder
    )


def test_a_project_keeps_the_side_it_was_made_on(home):
    assert _project("plain")["side"] == "chat"
    # The phone, a clone and a worktree say nothing, and all of them make coding projects.
    assert _project("cloned", home)["side"] == "code"
    assert _project("papers", side = "chat")["side"] == "chat"
    assert studio_db.set_chat_project_working_folder("papers", *home)["side"] == "chat"
    assert _project("papers", side = "code")["side"] == "chat"


def test_one_folder_has_a_project_on_each_side(home):
    _project("in-code", home, side = "code")
    assert studio_db.find_chat_project_by_working_folder(home[0], "chat") is None
    _project("in-chat", home, side = "chat")
    assert studio_db.find_chat_project_by_working_folder(home[0], "chat")["id"] == "in-chat"
    assert studio_db.find_chat_project_by_working_folder(home[0])["id"] == "in-code"


def _thread(key):
    return studio_db.upsert_chat_thread(
        {"id": key, "title": key, "modelType": "base", "createdAt": 1, "settings": {"codeToolsEnabled": False, "topK": 3}}
    )


def test_projects_from_before_stay_where_they_were(home, monkeypatch):
    _project("plain")
    _project("repo", home)
    _thread("talk")
    _thread("role-play")
    studio_db.upsert_chat_settings({"codeToolsEnabled": False, "toolsEnabled": False})
    path = studio_db.get_connection().execute("PRAGMA database_list").fetchone()[2]
    with sqlite3.connect(path) as old:
        old.execute("ALTER TABLE chat_projects DROP COLUMN side")
        old.execute("INSERT INTO chat_scene (thread_id, updated_at) VALUES ('role-play', 1)")
    monkeypatch.setattr(studio_db, "_schema_ready", set())
    sides = {project["id"]: project["side"] for project in studio_db.list_chat_projects()}
    assert sides == {"plain": "chat", "repo": "code"}
    # Files were off in Chat without anybody having chosen that, except where a character talks.
    assert studio_db.list_chat_settings() == {"toolsEnabled": False}
    assert studio_db.get_chat_thread("talk")["settings"] == {"topK": 3}
    assert studio_db.get_chat_thread("role-play")["settings"] == {"codeToolsEnabled": False, "topK": 3}


def _told(names, **more):
    tools = [{"type": "function", "function": {"name": name, "parameters": {}}} for name in names]
    return _build_tool_action_nudge(tools = tools, model_name = "Llama-3.3-70B-Instruct", **more)


def test_the_model_is_told_to_make_real_files_in_chat_only():
    chat = ("python", "edit_file", "view_image")
    for full in (False, True):
        assert "create .docx" in _told(chat, full_access_only = full)
        assert "create .docx" not in _told((*chat, "terminal"), full_access_only = full)
    assert "create .docx" not in _told(chat, user_folder = "plan")
    assert "create .docx" not in _told(("web_search",))
    in_folder = _told(chat, user_folder = True)
    assert "create .docx" in in_folder and _CHAT_FOLDER_TIP in in_folder
    assert _CHAT_FOLDER_TIP not in _told((*chat, "terminal"), user_folder = True)
