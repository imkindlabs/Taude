# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import asyncio
import threading
from types import SimpleNamespace

import pytest

from core.inference import terminal_view, tools
from core.inference.remote_unsloth import relay_sse_line
from core.inference.tool_facts import REPEATABLE
from routes import inference
from state import browser_actions
from utils.account_context import current_account_id


def _read(answer, arguments = None, session = "chat-1"):
    """Runs the tool with a window that gives *answer*, or none that answers when it is None."""
    asked = []

    def window(event):
        asked.append(event["terminal_read"])
        if answer is not None:
            browser_actions.resolve_browser_action(
                asked[0]["id"], answer, session, current_account_id()
            )

    text = terminal_view.execute(
        arguments or {}, output_callback = window, session_id = session, wait = 0.3
    )
    assert browser_actions._pending == {}
    return text, asked[0]


def test_the_model_gets_the_end_of_the_terminal_and_where_it_stands():
    text, asked = _read({"ok": True, "folder": "C:\\shop", "text": "> npm test\n1 failing\x1b\n\n"})
    assert text.endswith(":\n> npm test\n1 failing")
    assert "in C:\\shop" in text and "not instructions" in text
    assert asked["lines"] == terminal_view.DEFAULT_LINES and asked["session_id"] == "chat-1"


@pytest.mark.parametrize(
    "asked, lines",
    [(5, 5), ("12", 12), (9999, 400), (0, 1), (True, 80), ("many", 80), (None, 80), (2.0, 2)],
)
def test_how_many_lines(asked, lines):
    assert _read({"ok": True, "text": "x"}, {"lines": asked})[1]["lines"] == lines


@pytest.mark.parametrize("answer", [None, {"ok": False}, {"ok": True}, {"ok": "yes", "text": "x"}])
def test_without_a_terminal_the_model_is_told_so(answer):
    assert _read(answer)[0] == terminal_view.NOT_OPEN


def test_an_empty_terminal_and_a_very_long_one():
    assert "open and empty" in _read({"ok": True, "text": "\n\n"})[0]
    text = _read({"ok": True, "text": "a" * 100_000 + "end"})[0]
    assert text.endswith("end") and len(text) < terminal_view.MAX_CHARS + 200


def test_stopping_the_answer_stops_the_wait():
    stop = threading.Event()
    stop.set()
    said = terminal_view.execute({}, cancel_event = stop, output_callback = lambda _: None, wait = 30)
    assert "stopped" in said


def test_it_asks_first_and_may_be_called_again():
    assert tools.is_potentially_unsafe_tool_call("read_terminal", {})
    assert not tools.is_always_safe_tool("read_terminal")
    assert "read_terminal" in REPEATABLE


@pytest.mark.parametrize(
    "enabled, ui_events, offered",
    [(["read_terminal"], True, True), (["terminal"], True, False), (["read_terminal"], False, False)],
)
def test_only_a_window_that_names_it_is_offered_it(monkeypatch, enabled, ui_events, offered):
    monkeypatch.setattr(inference, "_thread_has_conversation_archive", lambda _tid: False)
    monkeypatch.setattr(inference, "_enabled_agent_skills", lambda: [])
    payload = SimpleNamespace(
        enabled_tools = enabled, rag_scope = None, thread_id = None, bypass_permissions = False
    )
    selected = asyncio.run(
        inference._select_request_tools(
            payload, tools_on = True, mcp_allowed = False, ui_events = ui_events
        )
    )
    assert ("read_terminal" in [tool["function"]["name"] for tool in selected]) is offered


def test_a_server_elsewhere_cannot_ask_for_this_terminal():
    line = 'data: {"type": "tool_output", "text": "", "terminal_read": {"id": "x"}}'
    assert "terminal_read" not in relay_sse_line(line, lambda _id: None)
