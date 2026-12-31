# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Chats that sit unused go to the archive, except those the user holds on to."""

import os
import sys
import time

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from auth.authentication import get_current_subject
from routes import chat_history
from storage import studio_db

DAY = 86_400_000
NOW = int(time.time() * 1000)


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    monkeypatch.setenv("UNSLOTH_STUDIO_PROJECTS_HOME", str(tmp_path / "Projects"))
    monkeypatch.setattr(studio_db, "_schema_ready", set())
    app = FastAPI()
    app.include_router(chat_history.router, prefix = "/api/chat")
    app.dependency_overrides[get_current_subject] = lambda: "test-user"
    return TestClient(app)


def _chat(id, days, **more):
    at = NOW - days * DAY
    studio_db.upsert_chat_thread(
        {"id": id, "title": id, "modelType": "base", "archived": False, "createdAt": at, "updatedAt": at, **more}
    )


def _look(client, days = 30, keep = ()):
    answer = client.post("/api/chat/archive-unused", json = {"days": days, "keep": list(keep)})
    assert answer.status_code == 200, answer.text
    return sorted(answer.json()["archived"])


def test_only_chats_nobody_used_go(client):
    _chat("old", 40)
    _chat("fresh", 3)
    _chat("starred", 40)
    _chat("asleep", 40)
    studio_db.update_chat_thread("asleep", {"sleepUntil": NOW + DAY})
    _chat("pinned", 40)
    client.post("/api/chat/pins/migrate", json = {"ids": ["pinned"]})
    pins = studio_db.get_chat_pins()
    assert pins == ["pinned"]
    # Every edit through the app counts as use, so take the marks of this setup back.
    conn = studio_db.get_connection()
    conn.execute("UPDATE chat_threads SET modified_at = NULL")
    conn.commit()
    conn.close()
    assert _look(client, keep = ["starred"]) == ["old"]
    assert studio_db.get_chat_thread("old")["archived"]
    assert _look(client, keep = ["starred"]) == []


def test_a_chat_brought_back_stays(client):
    _chat("old", 40)
    assert _look(client) == ["old"]
    client.patch("/api/chat/threads/old", json = {"archived": False})
    assert _look(client) == []


def test_a_comparison_goes_as_one(client):
    _chat("a1", 40, pairId = "a")
    _chat("a2", 40, pairId = "a")
    _chat("b1", 40, pairId = "b")
    _chat("b2", 2, pairId = "b")
    _chat("c1", 40, pairId = "c")
    _chat("c2", 40, pairId = "c")
    assert _look(client, keep = ["c"]) == ["a1", "a2"]


def test_other_windows_hear_of_it(client):
    _chat("old", 40)
    before = client.get("/api/chat/revision").json()["revision"]
    _look(client)
    assert client.get("/api/chat/revision").json()["revision"] > before


def test_never_is_not_a_number_of_days(client):
    assert client.post("/api/chat/archive-unused", json = {"days": 0}).status_code == 422
