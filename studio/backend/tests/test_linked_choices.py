# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""What a phone picks for a chat: it stays with the chat, and it never gets the phone more than it may have."""

from __future__ import annotations

import pytest

from core.linked_devices import overview, turns
from core.linked_devices.folding import RunFold
from core.linked_devices.view import changes, message_view
from routes import linked_devices as routes
from storage import linked_devices_db as devices
from storage import studio_db


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    devices.reset_for_tests()
    yield
    devices.reset_for_tests()


def turn(number = 1, **fields):
    return turns.Turn(messageId = f"message-{number}", runId = f"run-number-{number}", text = "Hi", **fields)


def tools(words = (), project = None, **settings):
    return turns.tool_fields(
        turn(), {"id": "t1"}, project, settings, supports_tools = True, full_access = False, words = words
    )


def test_a_new_chat_keeps_what_it_was_started_with():
    thread, _message = turns.save_user_message(
        turn(mode = "ask", effort = "low", search = True, connectors = ["mail"])
    )
    kept = studio_db.get_chat_thread(thread["id"])
    head = overview.thread_head(kept, None)
    assert (head["mode"], head["effort"], head["thinking"], head["search"]) == ("ask", "low", True, True)
    assert head["connectors"] == ["mail"] and head["full"] is False
    # The second message says nothing about it and goes by the chat.
    fields = tools(**turns._settings(kept, None))
    assert fields["permission_mode"] == "ask" and fields["confirm_tool_calls"] is True
    assert "web_search" in fields["enabled_tools"] and fields["mcp_server_ids"] == ["mail"]


def test_the_chat_goes_on_with_the_model_it_was_last_sent_to(monkeypatch):
    path = r"C:\Users\someone\models\Qwen4-35B-Q4_K_M.gguf"
    monkeypatch.setattr(turns, "loaded_model", lambda: {"id": path, "gguf": False})
    thread, _message = turns.save_user_message(turn(model = "external::a::qwen"))

    def after(wanted):
        turns.keep_model(studio_db.get_chat_thread(thread["id"]), wanted)
        kept = studio_db.get_chat_thread(thread["id"])
        return kept["modelId"], overview.thread_head(kept, None)["model"]

    assert after("external::b::other") == ("external::b::other", "external::b::other")
    # The computer keeps where the file lies, the device sees its name.
    assert after("Qwen4-35B-Q4_K_M") == (path, "Qwen4-35B-Q4_K_M")
    assert after("unsloth/Something-GGUF") == ("unsloth/Something-GGUF", "unsloth/Something-GGUF")


def test_a_new_chat_that_says_nothing_goes_by_the_computer():
    thread, _message = turns.save_user_message(turn())
    head = overview.thread_head(studio_db.get_chat_thread(thread["id"]), None)
    assert not {"mode", "effort", "search", "connectors"} & set(head)


@pytest.mark.parametrize(
    "wanted, settings, level, allowed",
    [
        (["mail"], {}, "full", True),
        (["mail"], {}, "chat", False),
        (["mail"], {"mcpEnabledForChat": True, "mcpChatServerIds": ["mail", "wiki"]}, "chat", True),
        (["mail"], {"mcpEnabledForChat": True, "mcpChatServerIds": ["wiki"]}, "chat", False),
        (["mail"], {"mcpEnabledForChat": True}, "chat", True),
        (["mail"], {"mcpEnabledForChat": False, "mcpChatServerIds": ["mail"]}, "chat", False),
        ([], {}, "chat", True),
        (None, {}, "chat", True),
    ],
)
def test_who_may_switch_on_an_app(wanted, settings, level, allowed):
    if allowed:
        turns.check_connectors(wanted, settings, level)
    else:
        with pytest.raises(turns.TurnRefused) as refused:
            turns.check_connectors(wanted, settings, level)
        assert refused.value.status == 403


def test_a_project_limits_the_apps():
    project = {"id": "p1", "side": "chat", "mcpServerIds": ["wiki"]}
    on = {"mcpEnabledForChat": True}
    assert tools(project = project, **on)["mcp_server_ids"] == ["wiki"]
    assert tools(project = project, mcpChatServerIds = ["mail", "wiki"], **on)["mcp_server_ids"] == ["wiki"]
    # Nothing left is no apps at all, and not all of them.
    assert tools(project = project, mcpChatServerIds = ["mail"], **on).get("mcp_enabled", False) is False
    assert "mcp_server_ids" not in tools(**on) and tools(**on)["mcp_enabled"] is True


def test_a_skill_called_by_its_name_works_with_everything_else_off(monkeypatch):
    monkeypatch.setattr(
        turns, "usable_skills",
        lambda _project: [{"name": "tidy-up"}, {"name": "inner", "user_invocable": False}],
    )
    off = {"codeToolsEnabled": False}
    assert "read_skill" in tools(words = ["@tidy-up please"], **off)["enabled_tools"]
    assert "read_skill" in tools(words = ["use @tidy-up."], **off)["enabled_tools"]
    for words in ("tidy-up", "me@tidy-up", "@tidy-up/x", "@inner", "@other"):
        assert tools(words = [words], **off)["enable_tools"] is False, words


def test_the_list_of_skills_and_one_switched_on():
    from core.inference.skills import create_skill, set_skill_enabled

    name = "tidy-up"
    create_skill(name, "Puts files in order.", "Look first, then move.")
    set_skill_enabled(name, False)
    assert routes.skills(None, {})["skills"] == [
        {"name": name, "about": "Puts files in order.", "on": False, "source": "agents"}
    ]
    assert routes.skill(name, None, {})["text"].strip() == "Look first, then move."
    assert routes.switch_skill(name, routes.SkillSwitch(on = True), {}) == {"name": name, "on": True}
    assert next(o for o in routes.skills(None, {})["skills"] if o["name"] == name)["on"] is True
    for call in (lambda: routes.skill("nope", None, {}), lambda: routes.switch_skill("nope", routes.SkillSwitch(on = True), {})):
        with pytest.raises(routes.HTTPException) as gone:
            call()
        assert gone.value.status_code == 404


def test_apps_are_told_by_name_only(monkeypatch):
    rows = [
        {"id": "mail", "display_name": "Mail", "is_enabled": 1, "url": "https://x/?key=secret", "headers": {"A": "secret"}},
        {"id": "wiki", "display_name": "Wiki", "is_enabled": 0, "url": "stdio:secret"},
    ]
    monkeypatch.setattr("storage.mcp_servers_db.list_servers", lambda: rows)
    told = routes.connectors(None, {})
    assert told["connectors"] == [{"id": "mail", "name": "Mail", "on": True}, {"id": "wiki", "name": "Wiki", "on": False}]
    assert told["usual"] == [] and "secret" not in str(told)


def test_what_every_chat_is_told():
    from core import chat_memory
    from utils.device_sync_settings import get_client_preferences, update_client_preferences

    update_client_preferences({"globalSystemPrompt": {"systemPrompt": "Be kind.", "systemVariables": "x=1"}, "spellcheck": False})
    chat_memory.update(None, "likes", "Short answers", 0)
    told = routes.instructions({})
    assert told["text"] == "Be kind." and told["memory"]["facts"] == [{"key": "likes", "text": "Short answers"}]

    told = routes.change_instructions(routes.Instructions(text = "  Talk short.\n", memory = True), {})
    assert told["text"] == "Talk short." and told["memory"]["on"] is True
    # What the desktop keeps beside it is not lost.
    kept = get_client_preferences()
    assert kept["globalSystemPrompt"] == {"systemPrompt": "Talk short.", "systemVariables": "x=1"}
    assert kept["spellcheck"] is False
    assert routes.change_instructions(routes.Instructions(text = ""), {})["text"] == ""


def test_what_it_remembers_can_be_forgotten():
    from core import chat_memory

    now = chat_memory.update(None, "likes", "Short answers", chat_memory.read()["revision"])
    now = chat_memory.update(None, "works_at", "A bakery", now)
    # An old picture of it must not decide.
    with pytest.raises(routes.HTTPException) as late:
        routes.change_instructions(routes.Instructions(forget = "likes", revision = now - 1), {})
    assert late.value.status_code == 409
    told = routes.change_instructions(routes.Instructions(forget = "likes", revision = now), {})
    assert [f["key"] for f in told["memory"]["facts"]] == ["works_at"]
    told = routes.change_instructions(routes.Instructions(forget = "*", revision = told["memory"]["revision"]), {})
    assert told["memory"]["facts"] == []


@pytest.mark.parametrize(
    ("method", "path"),
    [
        ("GET", "/api/linked/instructions"),
        ("PUT", "/api/linked/instructions"),
        ("POST", "/api/scheduled-tasks"),
        ("PATCH", "/api/scheduled-tasks/t1"),
        ("DELETE", "/api/scheduled-tasks/t1"),
        ("POST", "/api/scheduled-tasks/t1/run"),
    ],
)
def test_only_a_trusted_phone_changes_what_runs_later(method, path):
    from core.linked_devices import access

    assert access.may("full", method, path)
    assert not access.may("chat", method, path) and not access.may("watch", method, path)


# --- A voice call ---------------------------------------------------------------------------------


def loaded(monkeypatch, *levels):
    monkeypatch.setattr(
        turns, "loaded_model",
        lambda: {
            "id": "qwen", "tools": True, "vision": True, "efforts": list(levels),
            "thinking": {"supports_reasoning": bool(levels), "reasoning_style": "enable_thinking_effort", "reasoning_effort_levels": ["low", "medium", "high"]},
        },
    )
    monkeypatch.setattr("core.scheduled_tasks.scheduler._model_is_loaded", lambda _model: True)


def asked(one, level = "full"):
    thread, message = turns.save_user_message(one)
    return thread, turns.build_payload(
        one, thread, studio_db.list_chat_messages(thread["id"]), message["id"], timezone = "UTC", level = level
    )


def test_github_is_for_code_projects_on_a_trusted_phone(monkeypatch, tmp_path):
    loaded(monkeypatch)
    about = tmp_path.stat()
    for id, folder in (("code-1", (str(tmp_path), (about.st_dev, about.st_ino))), ("plain-1", None)):
        studio_db.upsert_chat_project({"id": id, "name": id, "createdAt": 1, "updatedAt": 1}, working_folder = folder)

    def offered(number, project = "code-1", level = "full"):
        return "github" in asked(turn(number, projectId = project, search = True), level)[1]["enabled_tools"]

    assert not offered(1)
    monkeypatch.setattr(turns.github_account, "connected", lambda: True)
    assert offered(2)
    assert not offered(3, level = "chat")
    assert not offered(4, project = "plain-1")


def test_what_is_said_on_a_call_gets_a_short_answer_at_once(monkeypatch):
    loaded(monkeypatch, "off", "low", "high")
    thread, fields = asked(turn(spoken = True, effort = "high"))
    assert fields["messages"][-1] == {"role": "user", "content": f"Hi\n\n{turns.SPOKEN}"}
    assert fields["enable_thinking"] is False
    # The effort chosen for the chat is still there when the call is over, and so is the message as it was said.
    assert overview.thread_head(studio_db.get_chat_thread(thread["id"]), None)["effort"] == "high"
    saved = studio_db.list_chat_messages(thread["id"])[-1]
    assert saved["content"] == [{"type": "text", "text": "Hi"}]
    assert message_view(saved)["spoken"] is True

    _thread, fields = asked(turn(2, threadId = thread["id"]))
    assert fields["messages"][-1]["content"] == "Hi" and fields["enable_thinking"] is True
    assert turns.SPOKEN not in str(fields["messages"])


def test_a_model_that_always_thinks_does_it_as_little_as_it_can(monkeypatch):
    loaded(monkeypatch, "low", "medium", "high")
    assert asked(turn(spoken = True, effort = "high"))[1]["reasoning_effort"] == "low"


def test_a_model_that_never_thinks_is_not_told_to(monkeypatch):
    loaded(monkeypatch)
    assert not {"enable_thinking", "reasoning_effort"} & set(asked(turn(spoken = True))[1])


def test_the_note_stands_beside_a_picture():
    content = turns._with_note([{"type": "image_url", "image_url": {"url": "data:"}}], "note")
    assert content[-1] == {"type": "text", "text": "note"} and len(content) == 2


# --- Commands that go on behind the answers --------------------------------------------------------


def test_what_runs_behind_a_chat_is_told_and_can_be_stopped(monkeypatch):
    from core.inference import tool_tasks

    thread, _message = turns.save_user_message(turn())
    task = tool_tasks.ToolTask(
        uid = "task-1", label = "bg-1", kind = "terminal", command = "npm run dev", account_id = tool_tasks._account_id(),
        thread_id = thread["id"], session_id = None, state = "running",
    )
    task.tee("ready\n")
    monkeypatch.setitem(tool_tasks._tasks, "task-1", task)

    told = routes.background(thread["id"], 60, {})["tasks"]
    assert [(t["id"], t["command"], t["state"], t["tail"]) for t in told] == [("task-1", "npm run dev", "running", "ready")]
    assert routes.background("another", 60, {})["tasks"] == []
    head = lambda: overview.thread_head(studio_db.get_chat_thread(thread["id"]), None)
    assert head()["background"] == 1

    # Only from its own chat.
    with pytest.raises(routes.HTTPException) as gone:
        routes.stop_background("another", "task-1", {})
    assert gone.value.status_code == 404 and not task.proc_cancel.is_set()
    routes.stop_background(thread["id"], "task-1", {})
    assert task.proc_cancel.is_set()
    task.state = "stopped"
    task.done.set()
    assert "background" not in head()


@pytest.mark.parametrize(
    ("text", "line"),
    [
        ("## Interest\n\nMoney **grows** by `r`.", "Interest Money grows by r."),
        ("| Year | Balance |\n|---:|:--|\n| 1 | $5 |", "Year · Balance 1 · $5"),
        ("- [x] Done\n- [ ] Open\n* Star\n> Said", "Done Open Star Said"),
        ("```python\na = b * c\n```", "a = b * c"),
        ("2 * 3 - 1 and a|b", "2 * 3 - 1 and a|b"),
    ],
)
def test_a_line_in_a_list_has_no_marks(text, line):
    from core.linked_devices.overview import without_marks

    assert without_marks(text) == line


def test_a_search_shows_words_and_still_finds_marked_names():
    import json

    from routes.linked_devices import _around

    saved = json.dumps([{"type": "text", "text": "| Year | Balance |\n|---|---|\n\nSee `__init__` and `**kwargs`."}])
    assert _around(saved, ["balance"]) == "Year · Balance See __init__ and kwargs."
    assert "`**kwargs`" in _around(saved, ["**kwargs"])
    assert _around(saved, ["type"]) is None


def test_how_full_a_chat_is_comes_from_the_totals_when_nothing_better_is_known():
    message = {"id": "a", "threadId": "t", "role": "assistant", "content": [], "createdAt": 1}
    fold = RunFold()
    fold.usage = {"prompt_tokens": 41_200, "completion_tokens": 900, "total_tokens": 42_100}
    assert message_view(message, fold = fold)["info"]["used"] == 42_100
    counted = {**message, "metadata": {"contextUsage": {"contextTokens": 40_000}}}
    assert message_view(counted, fold = fold)["info"]["used"] == 40_000
    fold.context = {"context_tokens": 39_000}
    assert message_view(counted, fold = fold)["info"]["used"] == 39_000


def test_the_phone_hears_what_happens_before_the_first_word_in_small_messages():
    message = {"id": "a", "threadId": "t", "role": "assistant", "content": [], "createdAt": 1}
    fold, views = RunFold(), [message_view(message, running = True)]

    def doing(**progress):
        fold.progress = progress
        views.append(message_view(message, fold = fold, running = True))
        return views[-1].get("doing"), changes(views[-2], views[-1])

    assert doing(phase = "compacting") == ({"what": "sum"}, [{"op": "doing", "id": "a", "doing": {"what": "sum"}}])
    # What the model still knew does not count, or it would begin at 80.
    assert doing(phase = "prefill", total = 20_000, cached = 16_000, processed = 17_000)[0] == {"what": "read", "share": 25}
    assert doing(phase = "prefill", total = 20_000, cached = 19_500, processed = 19_600)[0] is None
    # While words come, their count is no news.
    assert doing(phase = "decode", tokens = 12, tok_per_s = 40) == (None, [])
