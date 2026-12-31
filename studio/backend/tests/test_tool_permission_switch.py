# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Another permission picked while an answer runs counts from its next call on, and for one that waits."""

import sys
import threading
from pathlib import Path

import pytest
from fastapi import HTTPException

from state import tool_approvals as approvals
from utils.account_context import AccountContext, OWNER, as_api_caller, run_as

_TESTS_DIR = str(Path(__file__).resolve().parent)
if _TESTS_DIR not in sys.path:
    sys.path.insert(0, _TESTS_DIR)

LOOPS = ["safetensors", "llama_cpp", "studio"]


@pytest.fixture(autouse = True)
def clean(monkeypatch):
    monkeypatch.delenv("UNSLOTH_STUDIO_ALLOW_API_FULL_ACCESS", raising = False)
    monkeypatch.setenv("TAUDE_FOLDER_LOCK", "0")
    with approvals._lock:
        approvals._pending.clear()
    yield
    with approvals._lock:
        approvals._pending.clear()


def _run(loop, monkeypatch, *, mode, on_ask = None, on_run = None):
    from test_tool_full_access_upgrade import _run_two_calls

    cancel = threading.Event()
    asks, runs = [], []

    def execute(name, arguments, **kwargs):
        runs.append(kwargs)
        if on_run is not None and len(runs) == 1:
            on_run(cancel)
        return "OK"

    def answer(slot, approval_id, *args, **kwargs):
        asks.append(approval_id)
        if on_ask is not None and len(asks) == 1:
            on_ask(cancel)
        else:
            approvals.resolve_tool_decision(approval_id, "allow", session_id = "chat-a")
        return approvals.wait_tool_decision(slot, approval_id, timeout = 0.1)

    _run_two_calls(loop, monkeypatch, execute, answer, mode = mode, cancel = cancel)
    return asks, runs


@pytest.mark.parametrize("loop", LOOPS)
def test_a_waiting_call_goes_ahead_when_the_new_permission_would_not_ask(monkeypatch, loop):
    asks, runs = _run(
        loop,
        monkeypatch,
        mode = "ask",
        on_ask = lambda cancel: approvals.switch_tool_permission({cancel}, "auto"),
    )
    assert len(asks) == 1 and len(runs) == 2
    # Nobody approved the call itself, so it reaches nothing an approval would open.
    assert not any(call.get("host_access_approved") for call in runs)
    assert not any(call["disable_sandbox"] for call in runs)


@pytest.mark.parametrize("loop", LOOPS)
@pytest.mark.parametrize("began", ["off", "plan", "full"])
def test_an_answer_that_never_asked_asks_from_its_next_call(monkeypatch, loop, began):
    asks, runs = _run(
        loop,
        monkeypatch,
        mode = began,
        on_run = lambda cancel: approvals.switch_tool_permission({cancel}, "ask"),
    )
    assert len(runs) == 2
    assert len(asks) == 1
    assert runs[1]["disable_sandbox"] is False


def _waiting(cancel, asks):
    permissions = approvals.LiveToolPermissions("chat-a", cancel)
    approval_id = approvals.new_approval_id()
    slot = approvals.begin_tool_decision("chat-a", approval_id)
    approvals.bind_permission_upgrade(slot, permissions, asks = asks)
    return slot, permissions


def test_a_call_that_still_asks_keeps_waiting():
    cancel = threading.Event()
    slot, permissions = _waiting(cancel, lambda mode, bypass: mode == "auto")
    assert approvals.switch_tool_permission({cancel}, "auto") == 1
    assert permissions.apply("ask", False) == ("auto", False)
    assert not slot["event"].is_set()
    assert approvals.switch_tool_permission({cancel}, "off") == 1
    assert slot["event"].is_set() and approvals.let_by_mode(slot) == "off"


def test_only_the_named_answer_of_this_account_follows():
    cancel, other = threading.Event(), threading.Event()
    slot, permissions = _waiting(cancel, lambda mode, bypass: False)
    assert approvals.switch_tool_permission({other}, "off") == 0
    user = AccountContext("other", "other")
    assert run_as(user, approvals.switch_tool_permission, {cancel}, "off") == 0
    assert permissions.mode is None and not slot["event"].is_set()
    cancel.set()
    assert approvals.switch_tool_permission({cancel}, "off") == 0


def test_full_access_needs_the_same_right_as_anywhere_else(monkeypatch):
    cancel = threading.Event()
    slot, permissions = _waiting(cancel, lambda mode, bypass: not bypass)
    with pytest.raises(HTTPException):
        run_as(as_api_caller(OWNER), approvals.switch_tool_permission, {cancel}, "full")
    assert permissions.mode is None and not slot["event"].is_set()
    # With the folder lock on it stays the everyday permission.
    monkeypatch.setenv("TAUDE_FOLDER_LOCK", "1")
    approvals.switch_tool_permission({cancel}, "full")
    assert permissions.apply("ask", False) == ("auto", False)
    monkeypatch.setenv("TAUDE_FOLDER_LOCK", "0")
    approvals.switch_tool_permission({cancel}, "full")
    assert permissions.apply("ask", False) == ("full", True)


def test_a_new_answer_starts_with_its_own_permission():
    cancel = threading.Event()
    first = approvals.LiveToolPermissions("chat-a", cancel)
    approvals.switch_tool_permission({cancel}, "off")
    assert first.apply("ask", False) == ("off", False)
    assert approvals.LiveToolPermissions("chat-a", threading.Event()).apply("ask", False) == ("ask", False)


def test_the_route_finds_the_answer_by_the_id_it_was_asked_with():
    from routes import inference
    from test_api_key_tool_confirm import _client_for

    cancel = threading.Event()
    permissions = approvals.LiveToolPermissions("chat-a", cancel)
    with _client_for(OWNER) as client, inference._TrackedCancel(cancel, "run-1", track_run = False):
        send = lambda **body: client.post("/api/inference/tool-permission", json = body)
        assert send(cancel_id = "run-2", permission_mode = "ask").json() == {"changed": 0}
        assert send(cancel_id = "run-1", permission_mode = "ask").json() == {"changed": 1}
        assert permissions.apply("auto", False) == ("ask", False)
        assert send(cancel_id = "run-1", permission_mode = "anything").status_code == 422
    with _client_for(OWNER) as client:
        response = client.post(
            "/api/inference/tool-permission", json = {"cancel_id": "run-1", "permission_mode": "off"}
        )
        assert response.json() == {"changed": 0}


def test_plan_only_can_be_left_and_entered_while_it_runs():
    from utils.folder_lock import PLAN_ONLY_REFUSAL, plan_only

    planning = True
    run = plan_only(lambda name, arguments: "ran", lambda: planning)
    call = ("edit_file", {"path": "a.txt", "content": "x"})
    assert run(*call) == PLAN_ONLY_REFUSAL
    planning = False
    assert run(*call) == "ran"


def test_a_permission_picked_on_the_phone_reaches_the_running_answer(monkeypatch):
    from core.linked_devices import overview, turns
    from routes import inference, linked_devices

    cancel, elsewhere = threading.Event(), threading.Event()
    here = approvals.LiveToolPermissions("t1", cancel)
    other = approvals.LiveToolPermissions("t2", elsewhere)
    kept = []
    monkeypatch.setattr(linked_devices, "_thread", lambda thread_id: {"id": thread_id, "title": "Cart"})
    monkeypatch.setattr(turns, "keep_settings", lambda *args: kept.append(args))
    monkeypatch.setattr(overview, "thread_head", lambda thread, project: thread)
    monkeypatch.setattr(
        "storage.chat_generation_runs_db.list_active",
        lambda thread_id: [{"id": "run-1"}] if thread_id == "t1" else [],
    )
    with (
        inference._TrackedCancel(cancel, "run-1", track_run = False),
        inference._TrackedCancel(elsewhere, "run-2", track_run = False),
    ):
        linked_devices._change_kept("t1", linked_devices.ThreadChange(title = "New"), "chat")
        assert here.mode is None
        linked_devices._change_kept("t1", linked_devices.ThreadChange(mode = "plan"), "chat")
    assert (here.mode, other.mode) == ("plan", None)
    assert kept[-1][1]["permissionMode"] == "plan"
    # Full access is never the phone's to give.
    with pytest.raises(ValueError):
        linked_devices.ThreadChange(mode = "full")
