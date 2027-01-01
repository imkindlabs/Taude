# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import asyncio
from types import SimpleNamespace

import pytest

from core.inference import task_list, tools
from routes import inference


@pytest.mark.parametrize(
    "enabled, ui_events, tools_on, offered",
    [
        (["update_todos"], True, True, True),
        (["python"], True, True, False),
        (["update_todos"], False, True, False),
        (["update_todos"], True, False, False),
    ],
)
def test_the_checklist_is_offered_only_to_a_chat_tab_that_names_it(
    monkeypatch, enabled, ui_events, tools_on, offered
):
    monkeypatch.setattr(inference, "_thread_has_conversation_archive", lambda _tid: False)
    monkeypatch.setattr(inference, "_enabled_agent_skills", lambda: [])
    payload = SimpleNamespace(
        enabled_tools = enabled, rag_scope = None, thread_id = None, bypass_permissions = False
    )
    selected = asyncio.run(
        inference._select_request_tools(
            payload, tools_on = tools_on, mcp_allowed = False, ui_events = ui_events
        )
    )
    assert ("update_todos" in [tool["function"]["name"] for tool in selected]) is offered


def test_it_runs_without_asking_and_malformed_lists_are_errors_the_model_can_fix():
    assert tools.never_needs_approval("update_todos")
    todo = lambda status, step = "Fit": {"step": step, "status": status}
    for todos in (
        None,
        [],
        [todo("doing")],
        [todo("pending")] * (task_list.MAX_ITEMS + 1),
    ):
        assert task_list.execute({"todos": todos}).startswith("Error:"), todos


def _states(text):
    return [item["status"] for item in task_list.read_result(text)]


STEPS = {"goal": "I'm adding a cart.", "todos": [{"step": "Read"}, {"step": "Write"}, "Test"]}


def test_the_model_sends_its_steps_once_and_then_only_says_that_it_moves_on():
    chat = "todo-chat-1"
    begun = task_list.execute(STEPS, chat)
    assert begun.splitlines() == [
        "Task list updated: 0 of 3 done. Working on: Read.",
        "1. [>] Read",
        "2. [ ] Write",
        "3. [ ] Test",
    ]
    assert _states(task_list.execute({"next": True}, chat)) == ["completed", "in_progress", "pending"]
    assert _states(task_list.execute({"next": True}, chat)) == ["completed", "completed", "in_progress"]
    last = task_list.execute({"next": True}, chat)
    assert task_list.ALL_DONE in last and _states(last) == ["completed"] * 3
    assert task_list.execute({"next": True}, chat).startswith("Error:")


def test_steps_can_be_done_out_of_order_and_only_one_is_at_work():
    chat = "todo-chat-2"
    task_list.execute(STEPS, chat)
    assert _states(task_list.execute({"start": 3}, chat)) == ["pending", "pending", "in_progress"]
    assert _states(task_list.execute({"done": [3]}, chat)) == ["in_progress", "pending", "completed"]
    assert _states(task_list.execute({"done": [1], "start": 2}, chat)) == ["completed", "in_progress", "completed"]
    for wrong in ({"done": [4]}, {"start": 0}, {"start": True}):
        assert task_list.execute(wrong, chat).startswith("Error: there is no step"), wrong
    both = {"todos": [{"step": "a", "status": "in_progress"}, {"step": "b", "status": "in_progress"}]}
    assert _states(task_list.execute(both, chat)) == ["in_progress", "pending"]


def test_every_chat_has_a_list_of_its_own_and_one_without_is_told_to_send_it():
    task_list.execute(STEPS, "todo-chat-3")
    assert "no list yet" in task_list.execute({"next": True}, "todo-chat-4")
    assert "no list yet" in task_list.execute({"next": True})
    for at in range(task_list._MAX_KEPT + 5):
        task_list.execute(STEPS, f"todo-many-{at}")
    assert len(task_list._kept) == task_list._MAX_KEPT
    assert tools.execute_tool("update_todos", STEPS, session_id = "shared", thread_id = "todo-a")
    assert "no list yet" in tools.execute_tool(
        "update_todos", {"next": True}, session_id = "shared", thread_id = "todo-b"
    )


def test_saying_next_twice_is_not_the_same_call_again():
    from core.inference.tool_loop_controller import ToolLoopController

    loop = ToolLoopController(tools = [task_list.TOOL], thread_id = "todo-chat-5")

    def call(arguments):
        decision = loop.prepare_call(
            {"id": "c", "function": {"name": "update_todos", "arguments": arguments}}
        )
        loop.record_result(decision, task_list.execute(decision.arguments, "todo-chat-5"))
        return decision.action

    assert [call(STEPS), call({"next": True}), call({"next": True})] == ["execute"] * 3
    assert call(STEPS) == "duplicate"
