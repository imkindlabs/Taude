# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""What a finished answer leaves behind stays small, however long a chat goes on."""

from __future__ import annotations

import asyncio
import json

import pytest

from core.linked_devices.folding import fold_run
from storage import chat_generation_runs_db as runs
from storage import chat_run_upkeep as upkeep
from storage import studio_db

HOUR = 60 * 60 * 1000


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    studio_db.reset_schema_state_for_tests()
    runs.reset_schema_state_for_tests()
    yield
    runs.reset_schema_state_for_tests()
    studio_db.reset_schema_state_for_tests()


def _start(run_id, messages = None, **request):
    studio_db.upsert_chat_thread({"id": "t", "title": "T", "modelType": "base", "createdAt": 1, "updatedAt": 1})
    if studio_db.get_chat_message("t", f"u-{run_id}") is None:
        studio_db.upsert_chat_message(
            {"id": f"u-{run_id}", "threadId": "t", "role": "user", "content": [{"type": "text", "text": "Hi"}], "createdAt": 1}
        )
    messages = messages or [{"role": "user", "content": "Hi " * 500}]
    run, _new = runs.create_run(
        run_id = run_id, owner_subject = "unsloth", thread_id = "t", user_message_id = f"u-{run_id}",
        assistant_message_id = f"a-{run_id}", request_payload = {"model": "m", "messages": messages, **request},
    )
    return run


def _end(run_id, status = "completed"):
    return runs.finish_run(
        run_id, worker_token = runs.get_worker_token(run_id), status = status,
        pending_events = [("chunk", {"choices": [{"delta": {"content": "Money grows."}}]})],
    )


def _save(run_id, settled = True):
    message = studio_db.get_chat_message("t", f"a-{run_id}")
    metadata = {**message["metadata"], "generationSeq": runs.get_run(run_id)["lastEventSeq"], "generationSettled": settled}
    studio_db.upsert_chat_message({**message, "content": [{"type": "text", "text": "Money grows."}], "metadata": metadata})


def _sql(query, *args):
    conn = studio_db.get_connection()
    try:
        found = conn.execute(query, args).fetchall()
        conn.commit()
        return [tuple(row) for row in found]
    finally:
        conn.close()


def _events(run_id):
    return _sql("SELECT COUNT(*) FROM chat_generation_events WHERE run_id = ?", run_id)[0][0]


@pytest.mark.parametrize("status", ["completed", "failed"])
def test_the_copy_of_the_chat_goes_when_the_answer_ends(status):
    started = _start("r", enable_thinking = True)
    assert runs.get_run("r")["requestPayload"]["messages"]
    ended = _end("r", status)
    assert ended["requestPayload"] == {"model": "m", "enable_thinking": True, "messages": []}
    # The hash stays, so asking for the same run again still finds it.
    assert ended["requestHash"] == started["requestHash"]
    assert _start("r", enable_thinking = True)["id"] == "r"


def test_it_goes_for_a_stopped_answer_and_after_a_crash_too():
    _start("queued")
    assert runs.get_run("queued")["requestPayload"]["messages"]
    runs.request_cancel("queued")
    assert runs.get_run("queued")["requestPayload"]["messages"] == []
    _start("crashed")
    runs.reconcile_runs()
    assert runs.get_run("crashed")["requestPayload"]["messages"] == []


def test_a_line_that_was_continued_is_kept():
    line = {"role": "assistant", "content": "Money"}
    _start("r", [{"role": "user", "content": "Go on"}, line])
    assert _end("r")["requestPayload"]["messages"] == [line]


def test_a_long_chat_grows_with_its_length_and_not_with_its_square():
    said = []
    for turn in range(30):
        said += [{"role": "user", "content": "x" * 2000}]
        _start(f"r{turn}", list(said))
        _end(f"r{turn}")
    assert _sql("SELECT SUM(LENGTH(request_json)) FROM chat_generation_runs")[0][0] < 3000


def test_answers_from_before_are_tidied_as_well():
    _start("r")
    _end("r")
    old = json.dumps({"messages": [{"role": "user", "content": "secret"}], "model": "m"})
    _sql("UPDATE chat_generation_runs SET request_json = ?", old)
    assert upkeep.tidy() == 1
    assert _sql("SELECT request_json FROM chat_generation_runs") == [('{"messages":[],"model":"m"}',)]
    assert upkeep.tidy() == 0


def test_an_answer_being_written_keeps_everything():
    _start("r")
    assert upkeep.tidy(keep_events_ms = -HOUR) == 0
    assert runs.get_run("r")["requestPayload"]["messages"] and _events("r")


def test_the_pieces_go_once_the_chat_has_the_answer_and_nobody_reads_along():
    _start("r")
    _end("r")
    _save("r")
    assert upkeep.tidy() == 0 and _events("r") == 3
    assert upkeep.tidy(keep_events_ms = -HOUR) == 1
    assert _events("r") == 0 and runs.get_run("r")["lastEventSeq"] == 3
    assert studio_db.get_chat_message("t", "a-r")["content"] == [{"type": "text", "text": "Money grows."}]


def test_an_answer_nobody_saved_keeps_its_pieces():
    _start("r")
    _end("r")
    _save("r", settled = False)
    assert upkeep.tidy(keep_events_ms = -HOUR) == 0
    assert fold_run("r").content() == [{"type": "text", "text": "Money grows."}]


def test_who_comes_too_late_for_the_pieces_is_told():
    _start("r")
    assert not runs.events_are_gone("r", 0)
    _end("r")
    _save("r")
    assert not runs.events_are_gone("r", 0)
    upkeep.tidy(keep_events_ms = -HOUR)
    assert runs.events_are_gone("r", 1)
    # Who has read all of it has nothing to miss.
    assert not runs.events_are_gone("r", 3) and not runs.events_are_gone("other", 0)


@pytest.mark.parametrize("stored", ["not json", "[]", "null", '{"messages":"x"}', '{"messages":[]}', "{}"])
def test_a_request_it_cannot_read_is_left_as_it_is(stored):
    assert upkeep.without_messages(stored) == stored


def test_it_runs_now_and_then_and_stops_with_the_app(monkeypatch):
    times = []
    monkeypatch.setattr(upkeep, "_FIRST_AFTER_S", 0)
    monkeypatch.setattr(upkeep, "_EVERY_S", 0.01)

    def once():
        times.append(1)
        if len(times) == 1:
            raise RuntimeError("busy")

    monkeypatch.setattr(upkeep, "_tidy_every_account", once)

    async def day():
        upkeep.start()
        upkeep.start()
        while len(times) < 3:
            await asyncio.sleep(0.01)
        await upkeep.stop()
        done = len(times)
        await asyncio.sleep(0.05)
        assert len(times) == done

    asyncio.run(asyncio.wait_for(day(), 10))
