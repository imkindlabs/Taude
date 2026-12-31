# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A phone's private chat works like any other and leaves nothing behind."""

from __future__ import annotations

import asyncio
import json
import types
from unittest.mock import create_autospec

import pytest

from core.linked_devices import private, turns
from storage import linked_devices_db as devices
from storage import studio_db

SECRET = "zebra-umbrella-41"


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    devices.reset_for_tests()
    private._chats.clear()
    yield
    private._chats.clear()
    devices.reset_for_tests()


@pytest.fixture
def model(monkeypatch):
    """A model that answers with ``says``, one word at a time, and remembers what it was asked."""
    from routes import inference

    box = types.SimpleNamespace(says = ["Hello ", "there."], asked = [], hold = None)

    async def produce(payload, request, subject, *, cancel_on_disconnect, stopped = None):
        box.asked.append(payload)

        async def body():
            for word in box.says:
                yield f'data: {json.dumps({"model": "m", "choices": [{"delta": {"content": word}}]})}\n\n'
                if box.hold is not None:
                    await box.hold.wait()
            yield f'data: {json.dumps({"choices": [{"delta": {}, "finish_reason": "stop"}]})}\n\n'
            yield "data: [DONE]\n\n"

        return types.SimpleNamespace(status_code = 200, body_iterator = body())

    monkeypatch.setattr(
        inference, "produce_openai_chat_completions",
        create_autospec(inference.produce_openai_chat_completions, side_effect = produce),
    )
    monkeypatch.setattr(
        turns, "loaded_model",
        lambda: {"id": "m", "tools": True, "vision": True, "thinking": {}, "efforts": []},
    )
    return box


def say(text, number = 1, thread = None, device = "one", **fields):
    turn = turns.Turn(
        text = text, threadId = thread, messageId = f"message-{number}", runId = f"run-number-{number}",
        private = True, **fields,
    )
    return private.start_turn(
        turn, object(), "unsloth", device_id = device, level = "full", timezone = "UTC"
    )


async def settled(chat):
    while chat.run is not None:
        await asyncio.wait_for(chat.wake.wait(), 5)


def words(chat):
    return [
        "".join(p.get("x", "") for p in m["parts"] if p["t"] == "text") for m in private._views(chat)
    ]


def test_it_answers_and_nothing_is_written_down(model, tmp_path):
    async def go():
        begun = await say(f"Remember {SECRET}")
        assert begun["threadId"].startswith(private.PREFIX)
        chat = private.get(begun["threadId"], "one")
        await settled(chat)
        await say("And again", 2, chat.id)
        await settled(chat)
        return chat

    chat = asyncio.run(go())
    assert words(chat) == [f"Remember {SECRET}", "Hello there.", "And again", "Hello there."]
    # The second question went with everything before it.
    assert [m.role for m in model.asked[1].messages][-3:] == ["user", "assistant", "user"]
    assert studio_db.get_chat_thread(chat.id) is None
    for file in tmp_path.rglob("*"):
        if file.is_file():
            assert SECRET.encode() not in file.read_bytes(), file


def test_no_programs_files_or_background_work(model):
    async def go():
        begun = await say("Hi", search = True, mode = "auto")
        await settled(private.get(begun["threadId"], "one"))
        with pytest.raises(turns.TurnRefused):
            await say("Hi", 2, projectId = "p1")

    asyncio.run(go())
    asked = model.asked[0]
    assert "web_search" in asked.enabled_tools
    assert not {"terminal", "python", "edit_file", "write_file"} & set(asked.enabled_tools)
    assert asked.background_tool_calls is False
    assert getattr(asked, "user_message_id", None) is None


def test_another_phone_does_not_know_it(model):
    async def go():
        begun = await say("Hi")
        chat = private.get(begun["threadId"], "one")
        with pytest.raises(turns.TurnRefused) as refused:
            private.get(chat.id, "two")
        assert refused.value.status == 404
        assert private.stop("run-number-1", "two") is False
        with pytest.raises(turns.TurnRefused):
            await say("Me too", 2, chat.id, device = "two")
        await settled(chat)

    asyncio.run(go())


def test_stop_keeps_what_was_said(model):
    async def go():
        model.hold = asyncio.Event()
        begun = await say("Hi")
        chat = private.get(begun["threadId"], "one")
        while words(chat)[-1] == "":
            await asyncio.wait_for(chat.wake.wait(), 5)
        with pytest.raises(turns.TurnRefused) as busy:
            await say("More", 2, chat.id)
        assert busy.value.code == "busy"
        assert private.stop("run-number-1", "one") is True
        model.hold.set()
        await settled(chat)
        shown = private._views(chat)[-1]
        assert shown["parts"][0]["x"].startswith("Hello") and shown["info"]["incomplete"] == "cancelled"
        assert "running" not in shown

    asyncio.run(go())


def test_the_phone_follows_it_like_any_chat(model):
    async def go():
        begun = await say("Hi")
        chat = private.get(begun["threadId"], "one")
        lines = private.follow(chat, "one")
        first = json.loads(await anext(lines))
        assert first["op"] == "thread" and first["thread"]["private"] is True
        await settled(chat)
        ops = []
        while not ops or "running" in ops[-1].get("message", {"running": 1}):
            ops.append(json.loads(await asyncio.wait_for(anext(lines), 5)))
        assert ops[-1]["message"]["parts"][0]["x"] == "Hello there."
        private.end(chat)
        assert json.loads(await asyncio.wait_for(anext(lines), 5)) == {"op": "deleted"}

    asyncio.run(go())


def test_it_is_forgotten_when_the_phone_stays_away(model, monkeypatch):
    monkeypatch.setattr(private, "KEEP_SECONDS", 0.05)

    async def go():
        begun = await say("Hi")
        chat = private.get(begun["threadId"], "one")
        lines = private.follow(chat, "one")
        await anext(lines)
        await asyncio.sleep(0.15)
        assert private.get(chat.id, "one") is chat
        await lines.aclose()
        await asyncio.sleep(0.15)
        assert chat.id not in private._chats and not chat.messages

    asyncio.run(go())


def test_a_changed_question_replaces_what_came_after_it(model):
    async def go():
        begun = await say("First")
        chat = private.get(begun["threadId"], "one")
        await settled(chat)
        await say("Second", 2, chat.id)
        await settled(chat)
        await say("Instead", 3, chat.id, parentId = "", replaces = "message-1")
        await settled(chat)
        assert words(chat) == ["Instead", "Hello there."]
        assert set(chat.folds) == {m["id"] for m in chat.messages if m["role"] == "assistant"}

        again = turns.Turn(threadId = chat.id, messageId = "run-number-9", runId = "run-number-9")
        model.says = ["Better."]
        await private.answer_again(
            again, chat, "message-3", object(), "unsloth", level = "full", timezone = "UTC"
        )
        await settled(chat)
        assert words(chat) == ["Instead", "Better."]

    asyncio.run(go())


def test_the_same_message_twice_is_one_chat(model):
    async def go():
        first, second = await asyncio.gather(say("Hi"), say("Hi"))
        assert first == second
        assert len(private._chats) == 1 and len(model.asked) <= 1
        await settled(private.get(first["threadId"], "one"))
        assert len(model.asked) == 1

    asyncio.run(go())


def test_a_model_that_fails_says_so_in_the_chat(model, monkeypatch):
    from routes import inference

    async def broken(*_a, **_k):
        raise RuntimeError("out of memory")

    monkeypatch.setattr(inference, "produce_openai_chat_completions", broken)

    async def go():
        begun = await say("Hi")
        chat = private.get(begun["threadId"], "one")
        await settled(chat)
        shown = private._views(chat)[-1]
        assert shown["failed"] is True and shown["info"]["error"] == "out of memory"

    asyncio.run(go())


def test_the_oldest_makes_room(model):
    async def go():
        begun = [await say("Hi", n) for n in range(1, private.MOST + 2)]
        assert begun[0]["threadId"] not in private._chats
        assert len(private._chats) == private.MOST
        for one in begun[1:]:
            await settled(private.get(one["threadId"], "one"))

    asyncio.run(go())


def test_a_kept_one_is_a_normal_chat(model):
    async def go():
        begun = await say(f"Keep {SECRET}")
        chat = private.get(begun["threadId"], "one")
        await settled(chat)
        kept = private.keep(chat)
        private.end(chat)
        return kept

    kept = asyncio.run(go())
    saved = studio_db.list_chat_messages(kept["threadId"])
    assert studio_db.get_chat_thread(kept["threadId"])["title"] == f"Keep {SECRET}"
    assert [m["role"] for m in saved] == ["user", "assistant"]
    assert saved[1]["parentId"] == saved[0]["id"]
    assert saved[1]["content"] == [{"type": "text", "text": "Hello there."}]
