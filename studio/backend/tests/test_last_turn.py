# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A guess at the user's next message, against a small stand-in for llama-server."""

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from core.inference import last_turn

TOOLS = [{"type": "function", "function": {"name": "terminal", "parameters": {}}}]


class Backend:
    is_loaded = True
    markup_profile = None
    _auth_headers = None

    def __init__(self, url):
        self.base_url = url


@pytest.fixture
def server(monkeypatch):
    class Handler(BaseHTTPRequestHandler):
        said = ["run the ", "tests"]
        wait = 0.0
        timings: dict = {}
        bodies: list = []

        def do_POST(self):
            Handler.bodies.append(json.loads(self.rfile.read(int(self.headers["content-length"]))))
            self.send_response(200)
            self.end_headers()
            try:
                for piece in Handler.said:
                    chunk = {"choices": [{"delta": {"content": piece}}]}
                    self.wfile.write(f"data: {json.dumps(chunk)}\n\n".encode())
                    self.wfile.flush()
                    time.sleep(Handler.wait)
                self.wfile.write(f"data: {json.dumps({'choices': [], 'timings': Handler.timings})}\n\n".encode())
                self.wfile.write(b"data: [DONE]\n\n")
            except OSError:
                pass

        def log_message(self, *args):
            pass

    Handler.bodies = []
    httpd = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target = httpd.serve_forever, daemon = True).start()
    backend = Backend(f"http://127.0.0.1:{httpd.server_port}")
    monkeypatch.setattr(last_turn, "_turns", {})
    monkeypatch.setattr(last_turn, "_tries", {})
    yield backend, Handler
    httpd.shutdown()


def sent(**changes):
    return {
        "messages": [{"role": "system", "content": "S"}, {"role": "user", "content": "fix it"}],
        "tools": TOOLS,
        "chat_template_kwargs": {"enable_thinking": True, "preserve_thinking": True},
        "temperature": 1.0,
        **changes,
    }


def test_the_question_goes_behind_what_the_model_has_read(server):
    backend, handler = server
    payload = sent()
    last_turn.note(backend, "t1", payload)
    assert last_turn.ask("next", "t1", "Fixed.", "Hm, index 0.") == "run the tests"
    body = handler.bodies[0]
    assert body["messages"][:2] == payload["messages"], "or the whole chat is read again"
    assert body["tools"] == TOOLS and body["tool_choice"] == "none"
    assert body["messages"][2] == {"role": "assistant", "content": "Fixed.", "reasoning_content": "Hm, index 0."}
    assert body["chat_template_kwargs"] == payload["chat_template_kwargs"], "it may be part of the first line"
    assert body["messages"][-1]["role"] == "assistant" and body["continue_final_message"] is True
    assert body["temperature"] != payload["temperature"]
    assert payload == sent(), "the chat's own request stays as it was"


def test_only_the_chat_that_was_answered_last_is_asked(server):
    backend, handler = server
    assert last_turn.ask("next", "t1", "Fixed.") is None
    last_turn.note(backend, "t1", sent())
    last_turn.note(backend, "t2", sent())
    assert last_turn.ask("next", "t1", "Fixed.") is None
    last_turn.note(backend, None, sent())
    assert last_turn.ask("next", "t2", "Fixed.") is None
    assert not handler.bodies


def test_a_server_that_somebody_else_started_is_asked_too(server):
    backend, handler = server
    url = f"{backend.base_url}/v1/chat/completions"
    last_turn.note_server(url, {"authorization": "Bearer k"}, "t1", sent(model = "qwen", reasoning_effort = "high"))
    assert last_turn.ask("next", "t1", "Fixed.") == "run the tests"
    assert (handler.bodies[0]["model"], handler.bodies[0]["reasoning_effort"]) == ("qwen", "high")
    # Each server keeps the text of its own last chat.
    last_turn.note(backend, "t2", sent())
    assert last_turn.ask("next", "t1", "Fixed.") and last_turn.ask("next", "t2", "Fixed.")


@pytest.mark.parametrize("wrote", ["Run the tests!", [{"type": "text", "text": "run the tests"}]])
def test_the_user_s_own_words_are_not_offered_again(server, wrote):
    backend, handler = server
    last_turn.note(backend, "t1", sent(messages = [{"role": "user", "content": wrote}]))
    assert last_turn.ask("next", "t1", "They pass.") is None and handler.bodies


@pytest.mark.parametrize("reply, offered", [("Run the tests. Then commit.", False), ("Next: fix it or run the tests?", True)])
def test_the_answer_itself_is_not_offered_as_the_next_message(server, reply, offered):
    backend, handler = server
    last_turn.note(backend, "t1", sent())
    assert bool(last_turn.ask("next", "t1", reply)) is offered and handler.bodies


def test_a_model_that_was_put_away_is_not_asked(server):
    backend, handler = server
    last_turn.note(backend, "t1", sent())
    backend.is_loaded = False
    assert last_turn.ask("next", "t1", "Fixed.") is None and not handler.bodies


def test_a_model_that_only_thinks_is_left_alone_after_two_tries(server):
    backend, handler = server
    handler.said = [""]
    for _ in range(4):
        last_turn.note(backend, "t1", sent())
        assert last_turn.ask("next", "t1", "Fixed.") is None
    assert len(handler.bodies) == 2


def test_a_model_that_reads_the_whole_chat_again_is_asked_once(server):
    backend, handler = server
    handler.timings = {"prompt_n": 30_000, "cache_n": 12}
    for _ in range(3):
        last_turn.note(backend, "t1", sent())
        last_turn.ask("next", "t1", "Fixed.")
    assert len(handler.bodies) == 1


def test_reading_the_last_turn_again_is_not_held_against_a_model(server):
    backend, handler = server
    handler.timings = {"prompt_n": 30_000, "cache_n": 2_400}
    for _ in range(3):
        last_turn.note(backend, "t1", sent())
        assert last_turn.ask("next", "t1", "Fixed.") == "run the tests"


def test_a_run_that_is_just_being_put_away_is_waited_for(server, monkeypatch):
    from state import active_generations

    backend, handler = server
    left = [["t1"], ["t1"]]
    monkeypatch.setattr(active_generations, "active_thread_ids", lambda: left.pop() if left else [])
    last_turn.note(backend, "t1", sent())
    assert last_turn.ask("next", "t1", "Fixed.") == "run the tests"
    monkeypatch.setattr(active_generations, "active_thread_ids", lambda: ["t2"])
    monkeypatch.setattr(last_turn, "_PATIENCE_S", 0.2)
    with pytest.raises(last_turn.Busy):
        last_turn.ask("recap", "t1", "Fixed.")
    assert len(handler.bodies) == 1


def test_a_long_answer_that_is_read_once_is_fine(server):
    backend, handler = server
    handler.timings = {"prompt_n": 7_000, "cache_n": 40_000}
    for _ in range(3):
        last_turn.note(backend, "t1", sent())
        assert last_turn.ask("next", "t1", "Fixed.") == "run the tests"


def test_the_next_message_does_not_wait_for_a_guess(server):
    backend, handler = server
    handler.said, handler.wait = ["word "] * 40, 0.25
    last_turn.note(backend, "t1", sent())
    result: list = []
    asking = threading.Thread(target = lambda: result.append(last_turn.ask("next", "t1", "Fixed.")))
    asking.start()
    time.sleep(0.8)
    began = time.monotonic()
    last_turn.note(backend, "t1", sent())
    asking.join(5)
    assert result == [None] and time.monotonic() - began < 2


def test_one_that_was_given_up_can_be_asked_again(server):
    backend, _ = server
    last_turn.note(backend, "t1", sent())
    last_turn.give_up("t1")
    assert last_turn.ask("next", "t1", "Fixed.") == "run the tests"


def test_a_chat_with_very_large_pictures_is_not_kept(server, monkeypatch):
    backend, _ = server
    monkeypatch.setattr(last_turn, "_KEPT_CHARS", 100)
    picture = {"role": "user", "content": [{"type": "image_url", "image_url": {"url": "x" * 200}}]}
    last_turn.note(backend, "t1", sent(messages = [picture]))
    assert last_turn.find("t1") is None


@pytest.mark.parametrize(
    ("said", "shown"),
    [
        ('"run the tests"\n', "run the tests"),
        ("NONE", None),
        ('"yes push it', "yes push it"),
        ("thanks", None),
        ("继续", "继续"),
        ("None.", None),
        ("\n\nyes push it\nand more", "yes push it"),
        ("", None),
        ("x" * 200, None),
        ("<tool_call>", None),
        ("„Danke, mach weiter“", "Danke, mach weiter"),
    ],
)
def test_only_a_plain_line_is_shown(said, shown):
    assert last_turn.tidy(said) == shown


def test_a_recap_is_a_whole_sentence_or_nothing(server):
    backend, handler = server
    handler.said = ["→ The total is **fixed** in `cart.py`; the tests were not run.", " Next: run them, or te"]
    last_turn.note(backend, "t1", sent())
    assert last_turn.ask("recap", "t1", "Fixed.") == "The total is fixed in cart.py; the tests were not run."
    assert handler.bodies[0]["stop"] == ["\n"] and handler.bodies[0]["messages"][-1]["content"] == "→"
    assert last_turn.tidy_recap("→ Fixed") is None and last_turn.tidy_recap("") is None
    assert last_turn.tidy_recap("合計を直しました。次はテストです。") == "合計を直しました。次はテストです。"


def test_another_account_s_chat_is_not_asked_about(server, monkeypatch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from auth.authentication import get_current_subject
    from routes import last_turn as route

    backend, handler = server
    last_turn.note(backend, "t1", sent())
    app = FastAPI()
    app.include_router(route.router, prefix = "/api/inference")
    app.dependency_overrides[get_current_subject] = lambda: "test-user"
    client = TestClient(app)
    ask = lambda: client.post("/api/inference/next-message", json = {"thread_id": "t1", "reply": "Fixed."}).json()
    monkeypatch.setattr(route.studio_db, "get_chat_thread", lambda id: None)
    assert ask() == {"text": None, "busy": False} and not handler.bodies
    monkeypatch.setattr(route.studio_db, "get_chat_thread", lambda id: {"id": id})
    assert ask() == {"text": "run the tests", "busy": False}

    def busy(*_args):
        raise last_turn.Busy

    monkeypatch.setattr(last_turn, "ask", busy)
    assert ask() == {"text": None, "busy": True}
