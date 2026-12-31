# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A reply that no window saved is written into its chat by the server."""

from __future__ import annotations

import pytest

from core.inference import reply_fill
from storage import chat_generation_runs_db as runs
from storage import studio_db


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    studio_db.reset_schema_state_for_tests()
    yield
    studio_db.reset_schema_state_for_tests()


def _run(run_id = "r", *, end = "completed", chunks = ("Money ", "grows.")):
    studio_db.upsert_chat_thread({"id": "t", "title": "T", "modelType": "base", "createdAt": 1, "updatedAt": 1})
    studio_db.upsert_chat_message(
        {"id": f"u-{run_id}", "threadId": "t", "role": "user", "content": [{"type": "text", "text": "Hi"}], "createdAt": 1}
    )
    runs.create_run(
        run_id = run_id, owner_subject = "unsloth", thread_id = "t", user_message_id = f"u-{run_id}",
        assistant_message_id = f"a-{run_id}", request_payload = {"messages": [{"role": "user", "content": "Hi"}]},
    )
    conn = studio_db.get_connection()
    for text in chunks:
        runs._append_events_locked(conn, run_id, [("chunk", {"choices": [{"delta": {"content": text}}]})])
    if end:
        runs._append_events_locked(conn, run_id, [(f"run.{end}", {"status": end})])
        conn.execute("UPDATE chat_generation_runs SET status = ? WHERE id = ?", (end, run_id))
        runs._sync_assistant_status_locked(conn, run_id, end)
    conn.commit()
    conn.close()


def _reply(run_id = "r"):
    return studio_db.get_chat_message("t", f"a-{run_id}")


@pytest.mark.parametrize("end", ["completed", "failed", "cancelled"])
def test_an_ended_reply_gets_its_words(end):
    _run(end = end)
    assert _reply()["content"] == []
    assert reply_fill.fill("r") is True
    saved = _reply()
    assert saved["content"] == [{"type": "text", "text": "Money grows."}]
    assert saved["metadata"]["generationFilled"] is True
    # A window still has to replay it, so it is neither settled nor given a place to go on from.
    assert not saved["metadata"].get("generationSeq") and "generationSettled" not in saved["metadata"]
    assert reply_fill.fill("r") is False


def test_a_reply_still_being_written_is_left_alone():
    _run(end = None)
    assert reply_fill.fill("r") is False and _reply()["content"] == []


def test_what_a_window_saved_is_left_alone():
    _run()
    seq = runs.get_run("r")["lastEventSeq"]
    window = {**_reply(), "content": [{"type": "text", "text": "Mine"}]}
    window["metadata"] = {**window["metadata"], "generationSeq": seq, "generationSettled": True}
    studio_db.upsert_chat_message(window)
    assert reply_fill.fill("r") is False
    assert _reply()["content"] == [{"type": "text", "text": "Mine"}]


@pytest.mark.parametrize("knows", [True, False])
def test_a_window_can_still_settle_it_afterwards(knows):
    _run()
    before = _reply()
    reply_fill.fill("r")
    window = _reply() if knows else before
    window = {**window, "content": [{"type": "text", "text": "Money grows."}, {"type": "source", "id": "s", "url": "https://example.com"}]}
    window["metadata"] = {**window["metadata"], "generationSeq": runs.get_run("r")["lastEventSeq"], "generationSettled": True, "timing": {"tokensPerSecond": 40}}
    studio_db.upsert_chat_message(window)
    saved = _reply()
    assert len(saved["content"]) == 2 and saved["metadata"]["timing"] == {"tokensPerSecond": 40}


def test_at_the_start_every_empty_reply_is_filled():
    _run("one")
    _run("two", end = "failed")
    _run("silent", chunks = ())
    _run("busy", end = None)
    assert reply_fill.fill_all() == 2
    assert [bool(_reply(run)["content"]) for run in ("one", "two", "silent", "busy")] == [True, True, False, False]
    assert reply_fill.fill_all() == 0


def test_steps_keep_their_results_but_not_what_was_live():
    _run(end = None, chunks = ())
    conn = studio_db.get_connection()
    start = {"type": "tool_start", "tool_name": "bash", "tool_call_id": "c", "arguments": {"command": "ls"}}
    runs._append_events_locked(conn, "r", [("chunk", start), ("chunk", {"type": "tool_output", "tool_call_id": "c", "text": "a.py"})])
    conn.execute("UPDATE chat_generation_runs SET status = 'cancelled' WHERE id = 'r'")
    conn.commit()
    conn.close()
    assert reply_fill.fill("r") is True
    [step] = _reply()["content"]
    assert step["type"] == "tool-call" and "live" not in step and "toolApprovalId" not in step
