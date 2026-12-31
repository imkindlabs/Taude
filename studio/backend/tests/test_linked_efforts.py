# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The effort bar for a model behind a connection: the same stops the desktop shows, and never a level it lacks."""

from __future__ import annotations

import asyncio
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from core.linked_devices import efforts, servers, turns

ON_OFF = "{% for m in messages %}{{ m.content }}{% endfor %}{% if enable_thinking is false %}<think></think>{% endif %}"
LEVELS = (
    "{% set effort = reasoning_effort | default('high') %}{% if effort not in ('xhigh', 'high', 'low', 'off') %}"
    "{{ raise_exception('no') }}{% endif %}{% for m in messages %}{{ m.content }}{% endfor %}"
    "{% if effort == 'off' or enable_thinking is false %}<think></think>{% else %}<think>{{ effort }}{% endif %}"
)
PLAIN = "{% for m in messages %}{{ m.content }}{% endfor %}"


@pytest.fixture(autouse = True)
def _known(monkeypatch):
    from routes import providers

    monkeypatch.setattr(
        providers,
        "_model_catalog_cache",
        {
            "providers": {
                "openrouter": {
                    "qwen/qwen4-35b-a3b": {"reasoning": True, "toggle": True},
                    "z/glm-9": {"reasoning": True, "toggle": True, "efforts": ["high", "max"]},
                    "x/always-7b": {"reasoning": True},
                },
                "qwen": {"qwen4-max": {"reasoning": True, "toggle": True, "efforts": ["low", "high"]}},
                "openai": {"gpt": {"reasoning": True, "toggle": True, "efforts": ["low", "high"]}},
                "deepseek": {"v5": {"reasoning": True, "toggle": True, "efforts": ["low", "medium", "max"]}},
            }
        },
    )
    monkeypatch.setattr(servers, "_said", {})
    monkeypatch.setattr(servers, "_state", {})
    monkeypatch.setattr(efforts, "_indexed", None)


@pytest.mark.parametrize(
    ("kind", "model", "stops"),
    [
        # A server of one's own names the model as it likes: a repository, a file, a part of one.
        ("llama_cpp", "unsloth/Qwen4-35B-A3B-GGUF", ["off", "high"]),
        ("llama_cpp", r"C:\models\Qwen4-35B-A3B-UD-Q4_K_M.gguf", ["off", "high"]),
        ("llama_cpp", "GLM-9-Q4_K_M-00001-of-00003.gguf", ["off", "high", "max"]),
        ("vllm", "me/always-7b", []),
        ("llama_cpp", "my-own-thing", []),
        ("qwencloud", "qwen4-max", ["off", "high"]),
        ("deepseek", "v5", ["off", "low", "max"]),
        ("openai", "gpt", ["low", "high"]),
        ("github_copilot", "gpt", []),
        ("custom", "qwen4-35b-a3b", []),
    ],
)
def test_the_stops_of_a_connected_model(kind, model, stops):
    assert efforts.connection_stops(kind, model) == stops


def test_a_custom_connection_has_what_its_owner_said():
    def stops(**row):
        return efforts.connection_stops("custom", "x", row)

    assert stops(reasoning_config = {"enabled": True, "style": "reasoning_effort"}) == ["off", "low", "medium", "high"]
    assert stops(reasoning_config = {"enabled": True, "style": "chat_template_kwargs.enable_thinking"}) == ["off", "high"]
    assert stops(reasoning_config = {"enabled": False, "style": "thinking"}) == stops(reasoning_config = None) == []


@pytest.mark.parametrize(
    ("level", "stops", "sent"),
    [
        ("max", ["off", "low", "medium", "high"], "high"),
        ("low", ["high", "max"], "high"),
        ("medium", ["off", "high"], "high"),
        ("off", ["low", "high"], "low"),
        ("off", ["off", "high"], "off"),
        ("medium", [], "medium"),
        (None, ["low"], None),
        ("lowest", ["low", "high"], "lowest"),
    ],
)
def test_a_level_from_another_model_is_fitted(level, stops, sent):
    assert efforts.fit(level, stops) == sent


def test_a_model_with_a_level_of_its_own_gets_that_one():
    mine = ["off", "low", "high", "xhigh"]
    assert [efforts.fit(level, mine, "high") for level in ("medium", "low", "off", "max", None)] == ["high", "low", "off", "high", None]
    assert efforts.fit("xhigh", ["off", "high", "max"], "high") == "max"
    flags = {"supports_reasoning": True, "reasoning_style": "enable_thinking_effort", "reasoning_effort_levels": ["low", "high"]}
    assert efforts.usual({**flags, "reasoning_effort_default": "high"}) == "high"
    assert efforts.usual({**flags, "reasoning_effort_default": "medium"}) is None and efforts.usual(None) is None


class Server:
    """As much of a llama.cpp server as is asked."""

    def __init__(self, template, wait = 0.0, health = 200):
        self.asked = []
        outer = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                outer.asked.append(self.path)
                time.sleep(wait)
                body = json.dumps({"chat_template": template}).encode()
                self.send_response(health if self.path == "/health" else 200)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                try:
                    self.wfile.write(body)
                except OSError:
                    pass

            def log_message(self, *_args):
                pass

        self.http = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.address = f"http://127.0.0.1:{self.http.server_port}/v1"
        threading.Thread(target = self.http.serve_forever, daemon = True).start()

    def row(self, **more):
        return {
            "id": "c1", "provider_type": "llama_cpp", "base_url": self.address, "models": ["mine"],
            "is_enabled": True, **more,
        }


@pytest.mark.parametrize(
    ("template", "stops", "usual"),
    [(ON_OFF, ["off", "high"], None), (PLAIN, [], None), (LEVELS, ["off", "low", "high", "xhigh"], "high")],
)
def test_a_server_of_ones_own_says_it_itself(template, stops, usual):
    server = Server(template)
    asyncio.run(servers.ask([server.row()]))
    assert servers.state(server.row()) == "on"
    assert efforts.connection_stops("llama_cpp", "mine", server.row()) == stops
    assert efforts.connection_usual("llama_cpp", "mine", server.row()) == usual
    # Another connection with the same name for something else is not taken for it.
    assert efforts.connection_stops("llama_cpp", "mine", server.row(id = "c2")) == []
    loads = [path for path in server.asked if path.startswith("/props") and "autoload=false" not in path]
    assert not loads, "asking must not load a model"


def test_a_server_that_is_off_or_slow_holds_nobody_up():
    slow = Server(ON_OFF, wait = 5)
    off = {**slow.row(), "id": "c3", "base_url": "http://127.0.0.1:9/v1"}
    began = time.monotonic()
    asyncio.run(servers.ask([slow.row(), off, slow.row(is_enabled = False)], patience = 0.8))
    assert time.monotonic() - began < 3
    assert (servers.state(off), servers.state(slow.row())) == ("off", "on")
    assert efforts.connection_stops("llama_cpp", "mine", slow.row()) == []


def test_the_turn_sends_a_level_the_model_has(monkeypatch, tmp_path):
    from storage import providers_db

    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    row = {"id": "c1", "provider_type": "llama_cpp", "base_url": "http://127.0.0.1:9/v1", "is_enabled": True}
    monkeypatch.setattr(providers_db, "get_provider", lambda _id: row)

    def sent(effort):
        turn = turns.Turn(messageId = "message-1", runId = "run-number-1", text = "Hi", effort = effort, model = "external::c1::GLM-9")
        saved = [{"id": "message-1", "role": "user", "content": [{"type": "text", "text": "Hi"}], "createdAt": 1}]
        payload = turns.build_payload(turn, {"id": "t1"}, saved, "message-1", timezone = "UTC", level = "full")
        return payload.get("reasoning_effort")

    assert (sent("low"), sent("max"), sent("off")) == ("high", "max", "none")


def test_a_long_chat_is_shortened_as_the_desktop_would(monkeypatch, tmp_path):
    from storage import providers_db, studio_db

    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    row = {"id": "c1", "provider_type": "llama_cpp", "base_url": "http://127.0.0.1:9/v1", "is_enabled": True}
    everywhere: dict = {}
    monkeypatch.setattr(providers_db, "get_provider", lambda _id: row)
    monkeypatch.setattr(studio_db, "list_chat_settings", lambda: everywhere)

    def sent(**own):
        turn = turns.Turn(messageId = "message-1", runId = "run-number-1", text = "Hi", model = "external::c1::GLM-9")
        saved = [{"id": "message-1", "role": "user", "content": [{"type": "text", "text": "Hi"}], "createdAt": 1}]
        thread = {"id": "t1", "modelId": "external::c1::GLM-9", "settings": own}
        payload = turns.build_payload(turn, thread, saved, "message-1", timezone = "UTC", level = "full")
        return {k: v for k, v in payload.items() if k.startswith(("compact", "context_o"))}

    # The server's own window decides when, unless something was chosen.
    assert sent() == {"context_overflow": "truncate_oldest"}
    row.update(auto_compact_tokens = 60_000, compaction_mode = "rolling")
    assert sent() == {
        "context_overflow": "truncate_oldest", "compaction_mode": "rolling",
        "compaction_threshold": 60_000, "compaction_uncapped": True,
    }
    # The nearest choice counts: everywhere, the connection, its model, the model, this chat.
    shares = []
    for choose in (
        lambda: everywhere.update(autoCompactPercent = 50),
        lambda: row.update(auto_compact_percent = 60),
        lambda: row.update(auto_compact_percent_by_model = {"GLM-9": 65}),
        lambda: everywhere.update(autoCompactPercentByModel = {"external::c1::GLM-9": 70}),
    ):
        choose()
        shares.append(sent()["compaction_percent"])
    assert shares == [50, 60, 65, 70] and sent(autoCompactPercent = 75)["compaction_percent"] == 75
    everywhere["autoCompactEnabled"] = False
    assert sent() == {"compaction_mode": "rolling"}


def test_a_server_that_loads_its_model_is_starting():
    loading = Server(ON_OFF, health = 503)
    asyncio.run(servers.ask([loading.row()]))
    assert servers.state(loading.row()) == "starting"
    assert not any(path.startswith("/props") for path in loading.asked)
    # Another kind of server has no such word. One that refuses the key is up all the same.
    other = Server(ON_OFF, health = 401)
    asyncio.run(servers.ask([other.row(provider_type = "vllm")]))
    assert servers.state(other.row()) == "on"


def test_nobody_far_away_is_asked(monkeypatch):
    asked = []

    async def look(connection, _patience):
        asked.append(connection["base_url"])
        return "off"

    monkeypatch.setattr(servers, "_look", look)
    rows = [
        {"id": str(k), "provider_type": kind, "base_url": url, "is_enabled": True}
        for k, (kind, url) in enumerate(
            [("openai", "https://api.openai.com/v1"), ("ollama", "http://192.168.1.4:11434/v1"), ("custom", "")]
        )
    ]
    asyncio.run(servers.ask(rows))
    assert asked == ["http://192.168.1.4:11434/v1"]
