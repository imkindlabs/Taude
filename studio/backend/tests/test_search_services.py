# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The search service picked in Settings > Web search, against a local stand-in for each one."""

import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from types import SimpleNamespace

import httpx
import pytest

from core.inference import search_services, tools
from storage import credential_secrets, studio_db

KEY = "sk-very-secret"


@pytest.fixture
def service(tmp_path, monkeypatch):
    """Every request goes to a local server that records it and answers what ``answer`` says."""
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "studio"))
    monkeypatch.setattr(studio_db, "_schema_ready", set())
    credential_secrets.reset_schema_state_for_tests()
    seen = []
    state = SimpleNamespace(seen = seen, status = 200, payload = {"results": []}, headers = {})

    class Handler(BaseHTTPRequestHandler):
        def _reply(self):
            size = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(size) if size else b""
            seen.append(
                SimpleNamespace(
                    path = self.path,
                    headers = {k.lower(): v for k, v in self.headers.items()},
                    body = json.loads(body) if body else None,
                )
            )
            raw = state.payload if isinstance(state.payload, bytes) else json.dumps(state.payload).encode()
            self.send_response(state.status)
            for name, value in state.headers.items():
                self.send_header(name, value)
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        do_GET = do_POST = _reply

        def log_message(self, *_):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target = server.serve_forever, daemon = True).start()
    state.base = f"http://127.0.0.1:{server.server_port}"
    real = httpx.Client.stream

    def to_stand_in(self, method, url, **kwargs):
        if not str(url).startswith((state.base, "http://127.0.0.1:1/")):
            state.asked = str(url)
            url = state.base + httpx.URL(url).path
        return real(self, method, url, **kwargs)

    monkeypatch.setattr(httpx.Client, "stream", to_stand_in)
    free = []
    monkeypatch.setattr(tools, "_ddgs_text", lambda _c, q, *_: free.append(q) or [
        {"title": "Free", "href": "https://free.example/", "body": "from the free search"}
    ])
    monkeypatch.setattr(tools, "_wikipedia_search", lambda *a: free.append(a[0]) or [])
    monkeypatch.setattr(tools, "_image_search_or_none", lambda *a, **k: free.append("images"))
    monkeypatch.setattr(tools, "_web_search_images_suffix", lambda *a, **k: free.append("images") or "")
    state.free = free
    yield state
    server.shutdown()
    server.server_close()


def _row(**extra):
    return {"title": "A page", "url": "https://a.example/", **extra}


CASES = {
    "tavily": ({"results": [_row(content = "words")]}, "https://api.tavily.com/search", "authorization", f"Bearer {KEY}"),
    "exa": ({"results": [_row(highlights = ["words"])]}, "https://api.exa.ai/search", "x-api-key", KEY),
    "brave": (
        {"web": {"results": [_row(description = "words")]}},
        "https://api.search.brave.com/res/v1/web/search",
        "x-subscription-token",
        KEY,
    ),
}


@pytest.mark.parametrize("name", CASES)
def test_each_service_is_asked_its_own_way(service, name):
    service.payload, url, header, value = CASES[name]
    search_services.save_key(name, KEY)
    search_services.save_settings(service = name)
    text = tools._web_search("what is new", timeout = 10)
    assert "A page" in text and "https://a.example/" in text and "words" in text
    assert service.asked == url
    assert service.seen[0].headers[header] == value
    assert service.free == []


def test_searxng_is_asked_at_the_saved_address(service):
    service.payload = {"results": [_row(content = "words")]}
    search_services.save_settings(service = "searxng", searxng_url = service.base)
    assert "https://a.example/" in tools._web_search("what is new", timeout = 10)
    assert service.seen[0].path == "/search?q=what%20is%20new&format=json" or (
        service.seen[0].path == "/search?q=what+is+new&format=json"
    )
    service.status = 403
    with pytest.raises(search_services.SearchServiceError, match = "add json"):
        search_services.search("searxng", "q", 3, 10)


def test_blocked_and_allowed_sites_reach_the_service(service):
    policy = {"allowedDomains": ["a.example"], "blockedDomains": []}
    service.payload = {"results": [_row(content = "x"), {"title": "b", "url": "https://b.example/", "content": "y"}]}
    search_services.save_key("tavily", KEY)
    search_services.save_settings(service = "tavily")
    text = tools._web_search("q", timeout = 10, website_policy = policy)
    assert service.seen[0].body["include_domains"] == ["a.example"]
    # Whatever the service sends back, the app's own rule is applied again.
    assert "a.example" in text and "b.example" not in text


@pytest.mark.parametrize("status", [401, 403, 422, 429, 500, 302])
def test_a_failing_service_uses_the_free_search_only_when_allowed(service, status):
    service.status = status
    service.headers = {"Location": service.base + "/elsewhere"}
    search_services.save_key("brave", KEY)
    search_services.save_settings(service = "brave", fallback = True)
    text = tools._web_search("q", timeout = 10)
    assert "free.example" in text and "The free search was used instead." in text and KEY not in text
    # A redirect is not followed, so the key stays with its own service.
    assert len(service.seen) == 1
    service.free.clear()
    search_services.save_settings(fallback = False)
    text = tools._web_search("q", timeout = 10, include_images = True, image_queries = ["cat"])
    assert text.startswith("Search failed: Brave Search") and KEY not in text
    assert service.free == []


def test_without_fallback_nobody_else_sees_the_search(service):
    service.payload = {"results": [_row(content = "words")]}
    search_services.save_settings(service = "searxng", searxng_url = service.base, fallback = False)
    tools._web_search("private question", timeout = 10, include_images = True, image_queries = ["cat"])
    service.payload = {"results": []}
    assert tools._web_search("private question", timeout = 10) == tools.EMPTY_SEARCH_RESULTS[0]
    assert service.free == []


def test_no_answer_and_nonsense_are_said_plainly(service):
    service.payload = b"<html>"
    with pytest.raises(search_services.SearchServiceError, match = "could not be read"):
        search_services.search("exa", "q", 3, 10, key = KEY)
    with pytest.raises(search_services.SearchServiceError, match = "needs a key"):
        search_services.search("exa", "q", 3, 10)
    with pytest.raises(search_services.SearchServiceError, match = "could not be reached"):
        search_services.search("searxng", "q", 3, 5, searxng_url = "http://127.0.0.1:1")
    for odd in ([], {"web": None}, {"results": [1, {"url": 5}, {"title": "x"}]}):
        service.payload = odd
        assert search_services.search("brave", "q", 3, 10, key = KEY) == []


@pytest.mark.parametrize(
    "typed, saved",
    [
        ("localhost:8080", "http://localhost:8080"),
        ("https://s.example/searx/search?q=x", "https://s.example/searx"),
        (" http://10.0.0.2:8888/ ", "http://10.0.0.2:8888"),
    ],
)
def test_searxng_address_is_tidied(typed, saved):
    assert search_services.clean_searxng_url(typed) == saved


@pytest.mark.parametrize("typed", ["file:///etc/passwd", "http://", "http://a:b@host", "http://host:99999"])
def test_a_bad_searxng_address_is_refused(typed):
    with pytest.raises(ValueError):
        search_services.clean_searxng_url(typed)


def test_settings_never_give_the_key_back(service):
    from routes import settings as routes

    search_services.save_key("exa", KEY)
    answer = routes.update_web_search_settings(
        routes.WebSearchSettingsPayload(service = "exa", fallback = False), "me", None
    )
    assert answer.service == "exa" and answer.fallback is False
    assert {s.id: s.key_saved for s in answer.services}["exa"] is True
    assert KEY not in answer.model_dump_json()
    assert KEY not in repr(routes.WebSearchKeyPayload(key = KEY))
    assert studio_db.get_app_setting(search_services.SETTING) == {
        "service": "exa", "fallback": False, "searxng_url": ""
    }
    assert routes.delete_web_search_key("exa", "me", None).services[2].key_saved is False


def test_the_test_button_tries_the_unsaved_key(service):
    from routes import settings as routes

    service.payload = {"results": [_row(content = "words")]}
    answer = routes.try_web_search(routes.WebSearchTestPayload(service = "tavily", key = f" {KEY} "), "me", None)
    assert answer.ok and service.seen[0].headers["authorization"] == f"Bearer {KEY}"
    service.status = 401
    answer = routes.try_web_search(routes.WebSearchTestPayload(service = "tavily", key = KEY), "me", None)
    assert not answer.ok and "did not accept the key" in answer.message
    assert not search_services.key_saved("tavily")
