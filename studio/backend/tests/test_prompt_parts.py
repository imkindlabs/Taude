# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import asyncio

import pytest

from core.inference import external_provider, prompt_parts
from utils.account_context import AccountContext, run_as

TOOLS = [
    {"type": "function", "function": {"name": "terminal", "description": "run a command"}},
    {"type": "function", "function": {"name": "mcp__a__find", "description": "find a thing"}},
]
FACTS = "<remembered_facts>\nlikes tea\n</remembered_facts>"
MESSAGES = [
    {"role": "system", "content": f"Be kind.\n\n{FACTS}"},
    {"role": "user", "content": [{"type": "text", "text": "a private question"}]},
]


class Server:
    base_url = "http://127.0.0.1:8080/v1"
    provider_type = "llama_cpp"
    up, asked = True, 0

    def _auth_headers(self):
        return {}

    async def post(self, url, json, headers, timeout):
        self.asked += 1
        if not self.up:
            raise OSError("no such page")
        if url == "http://127.0.0.1:8080/tokenize":
            body = {"tokens": json["content"].split()}
        else:
            assert url == "http://127.0.0.1:8080/apply-template"
            told = [f"{tool['function']['name']} is a tool" for tool in json.get("tools", [])]
            body = {"prompt": " ".join([*told, *(m["content"] for m in json["messages"])])}
        return type("Answer", (), {"raise_for_status": lambda self: None, "json": lambda self: body})()


@pytest.fixture
def server(monkeypatch):
    found = Server()
    monkeypatch.setattr(external_provider, "_client", lambda: found)
    prompt_parts._sent.clear()
    return found


def parts(thread = "t"):
    return asyncio.run(prompt_parts.parts(thread))


def test_a_llama_cpp_server_counts_its_own_prompt(server):
    prompt_parts.note(server, "t", "qwen", MESSAGES, TOOLS)
    found = parts()
    assert found["exact"] and (found["system"], found["memory"]) == (2, 4)
    assert found["tools"] + found["mcp"] == 8 and found["mcp"] > 0
    assert (found["toolNames"], found["mcpNames"]) == (["terminal"], ["mcp__a__find"])
    asked = server.asked
    prompt_parts.note(server, "t", "qwen", [*MESSAGES, MESSAGES[1]], TOOLS)
    assert parts() == found and server.asked == asked


def test_other_servers_are_estimated_and_asked_nothing(server):
    server.provider_type = "openai"
    prompt_parts.note(server, "t", "gpt", MESSAGES, TOOLS)
    found = parts()
    assert not found["exact"] and server.asked == 0 and min(found["system"], found["memory"], found["tools"]) > 0


def test_an_older_server_is_estimated_and_asked_again(server):
    server.up = False
    prompt_parts.note(server, "t", "qwen", MESSAGES, TOOLS)
    assert parts()["exact"] is False
    server.up = True
    assert parts()["exact"] is True


def test_the_conversation_is_not_kept_and_accounts_stay_apart(server):
    prompt_parts.note(server, "t", "qwen", MESSAGES, TOOLS)
    assert "private question" not in str(prompt_parts._sent)
    assert run_as(AccountContext("other", "other"), prompt_parts._key, "t") not in prompt_parts._sent
    prompt_parts.note(server, None, "qwen", MESSAGES, TOOLS)
    for index in range(20):
        prompt_parts.note(server, str(index), "qwen", MESSAGES, TOOLS)
    assert len(prompt_parts._sent) == prompt_parts.CHATS_KEPT and parts("t") is None
