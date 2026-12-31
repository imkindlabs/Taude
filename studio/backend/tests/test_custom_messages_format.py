# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A custom connection whose server speaks the format of Anthropic's Messages API."""

import asyncio
import json

import httpx
import pytest

from core.inference import external_provider as ep
from core.inference.external_provider import ExternalProviderClient
from models.inference import ChatMessage
from models.providers import ProviderCreate
from routes.inference import _build_external_messages

QUESTION = [{"role": "system", "content": "Be brief."}, {"role": "user", "content": "Hi"}]
TOOL = {
    "type": "function",
    "function": {"name": "read_file", "description": "Reads", "parameters": {"type": "object"}},
}


def client(**changes):
    given = {"base_url": "http://localhost:8080", "api_key": "", "api_type": "messages", **changes}
    return ExternalProviderClient(provider_type = "custom", **given)


def ask(monkeypatch, events = (), using = None, model = "qwen4-35b", served_by = "", **changes):
    """One question; what the server got and what came back."""
    seen = {}

    def answer(request: httpx.Request) -> httpx.Response:
        if request.method == "GET":
            served = [{"id": model, "owned_by": served_by}] if served_by else []
            return httpx.Response(200 if served else 404, json = {"data": served})
        seen.update(path = request.url.path, headers = request.headers, body = json.loads(request.content))
        lines = "".join(
            f"event: {event['type']}\ndata: {json.dumps(event)}\n\n"
            for event in (*events, {"type": "message_stop"})
        )
        return httpx.Response(200, content = lines, headers = {"content-type": "text/event-stream"})

    monkeypatch.setattr(ep, "_http_client", httpx.AsyncClient(transport = httpx.MockTransport(answer)))
    for cache in ("_anthropic_output_caps", "_served_windows", "_served_owners"):
        monkeypatch.setattr(ep, cache, {})
    given = {"messages": QUESTION, "temperature": 0.6, "top_p": 0.95, "max_tokens": None, **changes}

    async def run():
        return [
            json.loads(line[6:])
            async for line in (using or client()).stream_chat_completion(model = model, **given)
            if line.startswith("data: {")
        ]

    return seen, asyncio.run(run())


def said(chunks):
    return "".join(
        choice["delta"].get("content") or "" for chunk in chunks for choice in chunk.get("choices") or []
    )


@pytest.mark.parametrize(
    "base", ["http://localhost:8080", "http://localhost:8080/", "http://localhost:8080/v1"]
)
def test_the_question_goes_to_messages_whichever_way_the_address_is_given(monkeypatch, base):
    seen, _ = ask(monkeypatch, using = client(base_url = base))
    assert seen["path"] == "/v1/messages"
    assert seen["headers"]["anthropic-version"]
    assert seen["body"]["system"] == "Be brief."
    assert seen["body"]["messages"] == [{"role": "user", "content": "Hi"}]
    assert seen["body"]["max_tokens"] > 0


def test_both_ways_of_sending_a_key_are_served(monkeypatch):
    seen, _ = ask(monkeypatch, using = client(api_key = "test-key"))
    assert seen["headers"]["x-api-key"] == "test-key"
    assert seen["headers"]["authorization"] == "Bearer test-key"
    # Anthropic's own server takes one of them.
    assert "Authorization" not in client(api_key = "k", base_url = "https://api.anthropic.com")._auth_headers()


def test_the_answer_and_its_thinking_come_through(monkeypatch):
    events = [
        {"type": "message_start", "message": {"usage": {"input_tokens": 9}}},
        {"type": "content_block_start", "index": 0, "content_block": {"type": "thinking", "thinking": ""}},
        {"type": "content_block_delta", "index": 0, "delta": {"type": "thinking_delta", "thinking": "Hm."}},
        {"type": "content_block_stop", "index": 0},
        {"type": "content_block_start", "index": 1, "content_block": {"type": "text", "text": ""}},
        {"type": "content_block_delta", "index": 1, "delta": {"type": "text_delta", "text": "Hello!"}},
        {"type": "content_block_stop", "index": 1},
        {"type": "message_delta", "delta": {"stop_reason": "end_turn"}, "usage": {"output_tokens": 4}},
    ]
    _, chunks = ask(monkeypatch, events)
    assert said(chunks) == "<think>Hm.</think>Hello!"


def test_the_speed_the_server_tells_is_passed_on(monkeypatch):
    told = {"predicted_n": 4, "predicted_ms": 80.0, "predicted_per_second": 50.0}
    done = {"type": "message_delta", "delta": {"stop_reason": "end_turn"}, "usage": {"output_tokens": 4}}
    chunks = ask(monkeypatch, [{**done, "timings": told}])[1]
    assert next(c["timings"] for c in chunks if c.get("usage")) == told


@pytest.mark.parametrize(("model", "shortened"), [("qwen4-35b", False), ("claude-opus-4-8", True)])
def test_taude_measures_the_speed_where_all_the_thinking_is_seen(model, shortened):
    asked = client()
    asked.set_header_context("t1", model)
    assert asked.folds_unseen_reasoning is shortened


def test_a_tool_call_comes_back_as_one(monkeypatch):
    events = [
        {
            "type": "content_block_start",
            "index": 0,
            "content_block": {"type": "tool_use", "id": "t1", "name": "read_file", "input": {}},
        },
        {
            "type": "content_block_delta",
            "index": 0,
            "delta": {"type": "input_json_delta", "partial_json": '{"path": "a.py"}'},
        },
        {"type": "content_block_stop", "index": 0},
        {"type": "message_delta", "delta": {"stop_reason": "tool_use"}, "usage": {"output_tokens": 4}},
    ]
    seen, chunks = ask(monkeypatch, events, tools = [TOOL])
    assert seen["body"]["tools"][0]["name"] == "read_file"
    assert '"name": "read_file"' in json.dumps(chunks)
    assert any(choice.get("finish_reason") == "tool_calls" for c in chunks for choice in c["choices"])


@pytest.mark.parametrize(
    ("effort", "thinking"),
    [
        (None, None),
        ("none", {"type": "disabled"}),
        ("low", {"type": "enabled", "budget_tokens": 1024}),
        ("medium", {"type": "enabled", "budget_tokens": 4096}),
    ],
)
def test_thinking_is_asked_for_in_the_formats_own_words(monkeypatch, effort, thinking):
    body = ask(monkeypatch, reasoning_effort = effort)[0]["body"]
    assert body.get("thinking") == thinking
    # Claude's rules about sampling next to thinking are not this server's.
    assert (body["temperature"], body["top_p"]) == (0.6, 0.95)


def test_llama_server_is_told_no_thinking_the_way_it_understands(monkeypatch):
    body = ask(monkeypatch, served_by = "llamacpp", reasoning_effort = "none")[0]["body"]
    assert body["chat_template_kwargs"] == {"enable_thinking": False}
    other = ask(monkeypatch, served_by = "vllm", reasoning_effort = "none")[0]["body"]
    assert "chat_template_kwargs" not in other


def test_thinking_leaves_room_for_the_answer(monkeypatch):
    body = ask(monkeypatch, reasoning_effort = "high", max_tokens = 4000)[0]["body"]
    assert (body["max_tokens"], body["thinking"]["budget_tokens"]) == (4000, 2000)


def test_nothing_only_anthropic_has_is_asked_of_another_server(monkeypatch):
    body = ask(monkeypatch, enabled_tools = ["web_search", "code_execution"], fast_mode = True)[0]["body"]
    assert not {"tools", "speed", "container", "output_config"} & body.keys()
    assert "cache_control" not in json.dumps(body)


def test_a_claude_model_behind_a_gateway_keeps_claudes_rules(monkeypatch):
    body = ask(monkeypatch, model = "claude-opus-4-8", reasoning_effort = "high")[0]["body"]
    assert body["thinking"]["type"] == "adaptive"
    assert "temperature" not in body


def test_ids_of_earlier_tool_calls_fit_the_format():
    call = {"id": "call:1", "type": "function", "function": {"name": "read_file", "arguments": "{}"}}
    history = [
        ChatMessage(role = "user", content = "Read it"),
        ChatMessage(role = "assistant", content = "", tool_calls = [call]),
        ChatMessage(role = "tool", content = "x = 1", tool_call_id = "call:1"),
    ]
    built = _build_external_messages(history, False, "custom", api_type = "messages")
    replayed = built[1]["tool_calls"][0]["id"]
    assert ":" not in replayed and built[2]["tool_call_id"] == replayed


def test_a_connection_can_be_saved_with_the_format():
    saved = ProviderCreate(
        provider_type = "custom", display_name = "Mine", base_url = "http://localhost:8080", api_type = "messages"
    )
    assert saved.api_type == "messages"
