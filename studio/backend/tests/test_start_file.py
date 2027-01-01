# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A connection's start file: Taude starts the server behind it, and only from the file the owner chose."""

import asyncio
import os
import socket
import sys
import time

import httpx
import pytest

from core.inference import start_file

WINDOWS = sys.platform == "win32"
SERVER = """
import http.server, os, sys, time
ready = time.time() + float(sys.argv[2])
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200 if time.time() >= ready else 503); self.end_headers(); self.wfile.write(b"{}")
    def log_message(self, *a): pass
print("loading", flush=True)
http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
"""


@pytest.fixture
def saved(monkeypatch):
    store = {}
    monkeypatch.setattr(start_file, "_saved", lambda: {k: dict(v) for k, v in store.items()})
    monkeypatch.setattr(start_file, "_save", lambda value: (store.clear(), store.update(value)))
    monkeypatch.setattr(start_file, "_runners", {})
    monkeypatch.setattr(start_file, "POLL_S", 0.05)
    return store


@pytest.fixture
def server(tmp_path):
    """A script that takes a moment to load, like a model."""
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
    (tmp_path / "server.py").write_text(SERVER)

    def script(line = None, name = "start model"):
        line = line or f'"{sys.executable}" server.py {port} 0.4'
        path = tmp_path / (name + (".bat" if WINDOWS else ".sh"))
        path.write_text(f"@echo off\n{line}\npause\n" if WINDOWS else f"#!/bin/sh\n{line}\n")
        return str(path)

    return {"id": "c1", "base_url": f"http://127.0.0.1:{port}/v1"}, script


def _up(connection) -> bool:
    try:
        return httpx.get(connection["base_url"] + "/models", timeout = 2).status_code == 200
    except httpx.HTTPError:
        return False


def test_a_message_waits_for_the_model_and_closing_the_app_stops_it(saved, server):
    connection, script = server
    start_file.choose("c1", script())

    async def go():
        await asyncio.gather(*(start_file.ensure_running(connection) for _ in range(3)))
        assert start_file.status("c1")["state"] == "running"
        assert _up(connection)
        first = start_file._runners["c1"].process.pid
        await start_file.ensure_running(connection)
        assert start_file._runners["c1"].process.pid == first
        await start_file.stop_all()

    asyncio.run(go())
    assert start_file.status("c1")["state"] == "stopped"
    assert not _up(connection)


def test_a_server_that_is_already_up_is_left_alone(saved, server, monkeypatch):
    connection, script = server
    start_file.choose("c1", script())
    monkeypatch.setattr(start_file, "_spawn", lambda *a: pytest.fail("started a second one"))

    async def up(_):
        return True

    monkeypatch.setattr(start_file, "_answers", up)

    async def go():
        await start_file.ensure_running(connection)
        await start_file.stop("c1")

    asyncio.run(go())


def test_it_comes_back_after_the_server_went_away(saved, server):
    connection, script = server
    start_file.choose("c1", script())

    async def go():
        await start_file.ensure_running(connection)
        await start_file.stop("c1")
        assert not _up(connection)
        await start_file.ensure_running(connection)
        assert _up(connection)
        await start_file.stop_all()

    asyncio.run(go())


def test_a_changed_file_never_runs(saved, server, tmp_path):
    connection, script = server
    path = script()
    start_file.choose("c1", path)
    with open(path, "a") as f:
        f.write("echo owned > owned.txt\n")

    async def go():
        with pytest.raises(start_file.StartFileError, match = "has changed since you selected it"):
            await start_file.ensure_running(connection)

    asyncio.run(go())
    assert not (tmp_path / "owned.txt").exists()
    assert start_file.status("c1")["state"] == "failed"
    # Choosing it again is how the owner says the change was theirs.
    start_file.choose("c1", path)
    assert start_file.status("c1")["state"] == "stopped"


@pytest.mark.skipif(not WINDOWS, reason = "elsewhere the checked bytes are what runs")
def test_the_file_cannot_be_changed_while_it_runs(saved, server):
    connection, script = server
    path = script()
    start_file.choose("c1", path)

    async def go():
        await start_file.ensure_running(connection)
        for change in (
            lambda: open(path, "a"),
            lambda: os.remove(path),
            lambda: os.rename(path, path + ".old"),
        ):
            with pytest.raises(PermissionError):
                change()
        await start_file.stop_all()

    asyncio.run(go())
    with open(path, "a") as f:
        f.write("rem mine again\n")


def test_a_script_that_fails_says_why(saved, server):
    connection, script = server
    start_file.choose("c1", script("echo error: model file not found\nexit 3"))

    async def go():
        with pytest.raises(start_file.StartFileError, match = "model file not found"):
            await start_file.ensure_running(connection)

    asyncio.run(go())


def test_opening_the_app_starts_only_what_was_asked_for(saved, server, monkeypatch):
    connection, script = server
    from storage import providers_db

    rows = [
        {**connection, "id": "on", "is_enabled": True},
        {**connection, "id": "off", "is_enabled": True},
        {**connection, "id": "disabled", "is_enabled": False},
    ]
    monkeypatch.setattr(providers_db, "list_providers", lambda: rows)
    path = script()
    start_file.choose("on", path)
    start_file.choose("off", path, on_open = False)
    start_file.choose("disabled", path)
    started = []

    async def start(row):
        started.append(row["id"])

    monkeypatch.setattr(start_file, "start", start)
    asyncio.run(start_file.start_on_open())
    assert started == ["on"]


@pytest.mark.parametrize(
    "url, here",
    [
        ("http://127.0.0.1:8080/v1", True),
        ("http://localhost:8080/v1", True),
        ("http://[::1]:8080/v1", True),
        ("http://192.0.2.7:8080/v1", False),
        ("http://0.0.0.0:8080/v1", False),
        ("https://api.example.com/v1", False),
        ("", False),
    ],
)
def test_only_an_address_of_this_computer_counts(url, here):
    assert start_file.on_this_computer(url) is here


@pytest.mark.parametrize("name", ["model.gguf", "run.exe", "notes.txt", "run.ps1"])
def test_only_a_script_can_be_a_start_file(saved, tmp_path, name):
    path = tmp_path / name
    path.write_text("x")
    with pytest.raises(start_file.StartFileError):
        start_file.choose("c1", str(path))
    assert saved == {}


def test_the_window_and_the_server_agree_on_what_a_start_file_is():
    from pathlib import Path

    rust = Path(__file__).parents[2] / "src-tauri" / "src" / "native_path_policy.rs"
    text = rust.read_text(encoding = "utf-8").split("START_FILE_EXTS: &[&str]")[1][:120]
    assert all(f'"{suffix[1:]}"' in text for suffix in start_file._SUFFIXES)


def _signed(path, secret, **changes) -> str:
    """What the desktop window hands over after its file dialog."""
    import base64
    import hashlib
    import hmac
    import json
    import uuid

    now, st = int(time.time() * 1000), os.stat(path)
    payload = {
        "version": 1,
        "operation": "start-server",
        "canonical_path": str(path),
        "path_kind": "start-file",
        "path_type": "file",
        "source_kind": "dialog",
        "token_id_hash": "x",
        "display_label": os.path.basename(path),
        "size_bytes": st.st_size,
        "modified_ms": st.st_mtime_ns // 1_000_000,
        "issued_at_ms": now,
        "expires_at_ms": now + 60_000,
        "nonce": uuid.uuid4().hex,
        **changes,
    }
    encode = lambda raw: base64.urlsafe_b64encode(raw).rstrip(b"=").decode()  # noqa: E731
    body = encode(json.dumps(payload).encode())
    return f"{body}.{encode(hmac.new(secret, body.encode(), hashlib.sha256).digest())}"


@pytest.fixture
def window(saved, server, monkeypatch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from routes import start_files
    from utils import native_path_leases

    connection, script = server
    secret = b"s" * 32
    monkeypatch.setattr(native_path_leases, "_CACHED_LEASE_SECRET", secret)
    monkeypatch.setattr(
        start_files.providers_db, "get_own_provider", lambda id: connection if id == "c1" else None
    )
    app = FastAPI()
    app.include_router(start_files.router, prefix = "/api/start-files")
    app.dependency_overrides[start_files._owner_in_the_app] = lambda: None
    return TestClient(app), connection, script(), secret


def test_the_window_can_choose_start_and_remove_one(window):
    client, connection, path, secret = window
    lease = _signed(path, secret)
    with client:
        chosen = client.put("/api/start-files/c1", json = {"native_path_lease": lease})
        assert chosen.status_code == 200, chosen.text
        assert chosen.json() == {"path": path, "on_open": True, "state": "stopped", "detail": None}
        assert client.put("/api/start-files/c1", json = {"native_path_lease": lease}).status_code == 400
        assert client.put("/api/start-files/c1", json = {"on_open": False}).json()["on_open"] is False
        assert client.post("/api/start-files/c1/start").json()["state"] == "starting"
        deadline = time.time() + 20
        while client.get("/api/start-files").json()["c1"]["state"] != "running":
            assert time.time() < deadline
            time.sleep(0.1)
        assert _up(connection)
        assert client.delete("/api/start-files/c1").status_code == 204
        assert client.get("/api/start-files").json() == {}
        assert not _up(connection)


@pytest.mark.parametrize(
    "forged",
    [
        {"operation": "link-documents"},
        {"path_kind": "document-folder"},
        {"expires_at_ms": 1, "issued_at_ms": 0},
    ],
)
def test_nothing_but_its_own_dialog_can_choose_one(window, saved, forged):
    client, _, path, secret = window
    for lease in (_signed(path, secret, **forged), _signed(path, b"x" * 32), path):
        answer = client.put("/api/start-files/c1", json = {"native_path_lease": lease})
        assert answer.status_code == 400, answer.text
    assert saved == {}


def test_a_connection_elsewhere_cannot_have_one(window, saved, monkeypatch):
    client, connection, path, secret = window
    connection["base_url"] = "https://api.example.com/v1"
    answer = client.put("/api/start-files/c1", json = {"native_path_lease": _signed(path, secret)})
    assert answer.status_code == 400 and "on this computer" in answer.json()["detail"]
    assert saved == {}


def test_only_the_owner_in_the_app_gets_in():
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from routes import start_files

    app = FastAPI()
    app.include_router(start_files.router, prefix = "/api/start-files")
    client = TestClient(app)
    for answer in (client.get("/api/start-files"), client.post("/api/start-files/c1/start")):
        assert answer.status_code in (401, 403)
