# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""What a model made in a chat reaches the phone: pictures as pictures, everything else as files to open."""

from __future__ import annotations

import json

import pytest

from core.linked_devices import access, view

FILES = [{"name": "out/sales 2026.csv", "size": 3000}, {"name": "chart.png", "size": 900}, {"name": ".env", "size": 4}]
SAVED = {"text": "Saved.", "images": ["chart.png"], "files": FILES, "sessionId": "t1"}
WRITTEN = f"Saved.\n__FILES__:{json.dumps(FILES)}\n__IMAGES__:{json.dumps(['chart.png'])}"


@pytest.fixture(autouse = True)
def project(monkeypatch):
    from storage import studio_db

    rows = {"t1": {"id": "t1"}, "t2": {"id": "t2", "projectId": "p1"}}
    monkeypatch.setattr(studio_db, "get_chat_thread", rows.get)


def shown(result, thread = "t1", tool = "python"):
    part = {"type": "tool-call", "toolCallId": "c", "toolName": tool, "args": {}, "result": result}
    return view.message_view({"id": "m", "threadId": thread, "role": "assistant", "content": [part]})["parts"][0]


@pytest.mark.parametrize("result", [SAVED, WRITTEN])
def test_a_step_brings_the_pictures_and_files_it_made(result):
    step = shown(result)
    assert step["out"] == "Saved." and step["state"] == "done"
    assert step["files"] == [
        {"src": "/api/inference/sandbox/t1/out/sales%202026.csv", "title": "sales 2026.csv", "size": 3000}
    ]
    (picture,) = step["pictures"]
    path, _, version = picture["src"].partition("?v=")
    assert (path, picture["title"], len(version)) == ("/api/inference/sandbox/t1/chart.png", "chart.png", 8)
    for address in (path, step["files"][0]["src"]):
        assert access.may("watch", "GET", address)


def test_the_files_of_a_project_lie_in_its_folder():
    step = shown(WRITTEN, "t2")
    assert step["files"][0]["src"].startswith("/api/inference/sandbox/project-p1/out/")


@pytest.mark.parametrize(
    ("tool", "result"),
    [
        ("mcp__files__read", WRITTEN),
        ("web_search", SAVED),
        ("python", "Saved.\n__FILES__:[not a list"),
        ("python", "Saved."),
        ("python", {**SAVED, "sessionId": "../t2"}),
        ("python", {**SAVED, "files": [None, {"name": 3}, {"name": "a/../../b.txt"}], "images": [None]}),
    ],
)
def test_nobody_else_can_name_files(tool, result):
    step = shown(result, tool = tool)
    assert "files" not in step and "pictures" not in step
    assert "Saved." in step["out"]
