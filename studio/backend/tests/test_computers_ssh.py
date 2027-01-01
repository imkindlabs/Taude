# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Computers over SSH. The other end is a real SSH server on this computer's own loopback; only what its
shell would answer is made up. Nothing here looks into the real ``~/.ssh`` or asks the real agent."""

import asyncio
import base64
import hashlib
import json
import os
import re
import shlex
import shutil
import socket
import subprocess
import sys
import threading
import time
import zipfile
from importlib import metadata
from pathlib import Path

import httpx
import pytest
import uvicorn
from fastapi import FastAPI, HTTPException, Request

asyncssh = pytest.importorskip("asyncssh")

from core.computers import door, line, ssh, ssh_session, ssh_setup
from core.linked_devices import access, box, gate, link, loopback, pairing
from routes import computers as routes
from storage import computers_db
from storage import linked_devices_db as devices
from utils.taude_version import TAUDE_VERSION, age

PASSWORD = "sea-otter-7"


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "home"))
    mine = tmp_path / "dot-ssh"
    mine.mkdir()
    monkeypatch.setattr(ssh, "folder", lambda: mine)
    monkeypatch.setattr(ssh, "_agent", lambda: str(tmp_path / "no-agent"))
    monkeypatch.setattr(ssh, "_config", lambda: [str(mine / "config")] if (mine / "config").is_file() else [])
    monkeypatch.setattr(link, "computer_name", lambda: "Study")

    def forget():
        for store in (devices, computers_db):
            store.reset_for_tests()
        line._known.clear()
        ssh._tunnels.clear()
        ssh._answered.clear()
        ssh._waiting.clear()
        ssh_session.current = None

    forget()
    yield mine
    forget()


# Which Taude runs over there.
THERE = {"version": TAUDE_VERSION}


async def _app(scope, receive, send):
    """Stands in for the app over there."""
    told = {"computer": "Study", "addresses": [], "platform": "linux", "path": scope["path"], "version": THERE["version"]}
    await send({"type": "http.response.start", "status": 200, "headers": [(b"content-type", b"application/json")]})
    await send({"type": "http.response.body", "body": json.dumps(told).encode()})


@pytest.fixture
def server(monkeypatch):
    """The port of Taude's server over there. Only the loopback leads to it."""
    monkeypatch.setattr("auth.authentication.create_access_token", lambda subject, _left, **_how: f"for-{subject}")
    monkeypatch.setattr(link, "told_to_device", lambda: {"computer": "Study", "addresses": []})
    made = uvicorn.Server(uvicorn.Config(loopback.LoopbackDoor(_app), host = "127.0.0.1", port = 0, log_level = "error", lifespan = "off"))
    sock = socket.socket()
    sock.bind(("127.0.0.1", 0))
    thread = threading.Thread(target = lambda: made.run(sockets = [sock]), daemon = True)
    thread.start()
    while not made.started:
        time.sleep(0.01)
    monkeypatch.setattr(door, "running", lambda: sock.getsockname()[1])
    yield sock.getsockname()[1]
    made.should_exit = True
    thread.join(5)


class Box:
    """A computer with an SSH server and, mostly, Taude on it."""

    def __init__(self, **how):
        self.password = how.get("password", PASSWORD)
        self.code = how.get("code")
        self.taude = how.get("taude", True)
        self.patience = how.get("patience", 60)
        self.stops = how.get("stops", lambda: {"stopped": True})
        self.host_key = asyncssh.generate_private_key("ssh-ed25519")
        self.keys = set(how.get("keys", ()))
        self.tried, self.visits, self.scripts, self.files, self.led_to = [], 0, [], {}, []
        self.port = 0
        self._listener = None
        self._lines = []
        self.turn_away = 0

    async def __aenter__(self):
        await self.open()
        return self

    async def __aexit__(self, *_):
        await self.close()

    async def open(self):
        here = self

        class Login(asyncssh.SSHServer):
            def connection_made(self, connection):
                here.visits += 1
                here._lines.append(connection)
                if here.turn_away and here.tried:
                    here.turn_away -= 1
                    connection.abort()

            def begin_auth(self, _user):
                return True

            def password_auth_supported(self):
                return here.password is not None

            def validate_password(self, user, password):
                here.tried.append(password)
                return (user, password) == ("ada", here.password)

            def public_key_auth_supported(self):
                return True

            def validate_public_key(self, user, key):
                return user == "ada" and _data(key) in here.keys

            def kbdint_auth_supported(self):
                return here.code is not None

            def get_kbdint_challenge(self, _user, _lang, _submethods):
                return "Two steps", "Look at your phone.", "", [("Code: ", False)]

            def validate_kbdint_response(self, _user, responses):
                return list(responses) == [here.code]

            def connection_requested(self, host, port, *_):
                here.led_to.append((host, port))
                return True

        self._listener = await asyncssh.listen(
            "127.0.0.1", self.port, server_factory = Login, server_host_keys = [self.host_key],
            process_factory = self._run, login_timeout = self.patience, encoding = None,
        )
        self.port = self._listener.get_port()

    async def close(self):
        self._listener.close()
        for one in self._lines:
            one.abort()
        self._lines.clear()
        await asyncio.wait_for(self._listener.wait_closed(), 5)

    async def restart(self):
        await self.close()
        await self.open()

    async def _run(self, process):
        data = await process.stdin.read()
        said, code = await asyncio.to_thread(self._answer, process.command, data)
        process.stdout.write(said.encode())
        process.exit(code)

    def _answer(self, command, data):
        if command.startswith("echo "):
            return command[5:] + "\n", 0
        if "cat > " in command:
            name = command.rsplit("cat > ", 1)[1].strip("'")
            self.files[name.rsplit("/", 1)[1]] = data
            return "", 0
        text = data.decode()
        self.scripts.append(text)
        if "@taude-" in text:
            told = {
                "system": "Linux", "machine": "x86_64", "label": "Debian 13", "libc": "glibc 2.41", "home": "/home/ada/.taude/studio",
                "free": str(50 << 20), "gpu": "RTX 6000",
            }
            if self.taude:
                told["python"] = "/home/ada/.taude/studio/unsloth_studio/bin/python"
            return "".join(f"@taude-{name}={value}\n" for name, value in told.items()), 0
        if "-m studio.door " in text:
            words = shlex.split(text.split("-m studio.door ", 1)[1].split(" < ")[0])
            asked = dict(zip(words[1::2], words[2::2]))
            if words[0] == "stop":
                told = self.stops()
            else:
                told = door.close_door(asked["--id"]) if words[0] == "close" else door.open_door(
                    asked["--name"], asked["--platform"], asked.get("--id"))
            return f"Welcome to Debian\n{door.MARK}{json.dumps(told)}\n", 0
        if "echo taude-kept" in text:
            self.keys.add(re.search(r"ssh-ed25519 (\S+)", text)[1])
            return "taude-kept\n", 0
        if "grep -vF" in text:
            self.keys.discard(re.search(r"grep -vF (\S+)", text)[1].strip("'"))
            return "", 0
        if "rm -f" in text and ssh.UNFINISHED in text:
            self.taude = True
        return "", 0


def _data(key):
    return key.export_public_key().decode().split()[1]


async def _meet(place, computer_id = None, slowly = 0.0, update = False, **answers):
    """Go through the questions as a person would. Returns the session and what it asked."""
    now = await ssh_session.start(ssh.place_of(place) if isinstance(place, str) else place, routes.keep, computer_id, update = update)
    asked = []
    until = time.monotonic() + 20
    while not now.over:
        assert time.monotonic() < until, (now.view(), asked)
        question = now.question
        if question is not None:
            asked.append(question)
            answer = answers[question["kind"]]
            answer = answer.pop(0) if isinstance(answer, list) else answer
            await asyncio.sleep(answer.get("wait", slowly))
            assert now.answer(question["id"], answer)
        await asyncio.sleep(0.01)
    return now, asked


YES = {"yes": True}


def _typed(value = PASSWORD, key = True):
    return {"value": value, "key": key}


def _start_again():
    """What is left when the app was closed: only what is saved."""
    for tunnel in ssh._tunnels.values():
        tunnel.close()
    ssh._tunnels.clear()
    ssh._answered.clear()
    ssh._waiting.clear()
    ssh._doors.clear()
    line._known.clear()


# --- Signing in ----------------------------------------------------------------------------------


def test_from_an_address_to_an_answer_and_quietly_the_next_time(server):
    async def go():
        async with Box() as far:
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = [_typed("wrong"), _typed()])
            assert (now.state, now.problem) == ("done", None)
            assert [one["kind"] for one in asked] == ["host", "password", "password"]
            assert asked[0]["fingerprint"] == far.host_key.get_fingerprint()
            assert [one["wrong"] for one in asked[1:]] == [False, True]
            # Only the server's port over there is used, and only on its own loopback.
            answer = await (await line.get(now.computer)).call("GET", "/api/health")
            assert (answer.status, (await answer.json())["path"]) == (200, "/api/health")
            assert set(far.led_to) == {("127.0.0.1", server)}

            _start_again()
            far.tried.clear()
            await far.restart()
            assert await (await line.get(now.computer)).hello()
            assert far.tried == [], "the key that was left there is enough"
            return now.computer

    computer_id = asyncio.run(go())
    [device] = devices.list_all()
    assert (device["id"], device["level"]) == (computer_id, access.ALL)
    row = computers_db.get(computer_id)
    assert (row["name"], row["ssh"]["user"], row["addresses"]) == ("Study", "ada", [])
    assert PASSWORD not in json.dumps(row, default = str)


def test_without_leaving_a_key_the_password_ends_with_the_app(server):
    async def go():
        async with Box() as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed(key = False))
            assert now.state == "done" and far.keys == set()
            # As long as the app runs, a broken line comes back by itself.
            await far.restart()
            line._known.clear()
            assert await (await line.get(now.computer)).hello()
            _start_again()
            visits = far.visits
            computer = await line.get(now.computer)
            assert not await computer.hello()
            assert computer.problem == "sign_in"
            tried = far.visits
            assert tried == visits + 1
            assert not await computer.hello()
            assert far.visits == tried, "nobody is locked out by a program that keeps knocking"
            again, asked = await _meet(computers_db.get(now.computer)["ssh"], now.computer, password = _typed(key = False))
            assert (again.state, again.computer) == ("done", now.computer)
            assert [one["kind"] for one in asked] == ["password"]
            assert await (await line.get(now.computer)).hello()

    asyncio.run(go())
    assert len(computers_db.list_all()) == len(devices.list_all()) == 1


def test_a_computer_that_is_not_the_one_from_before_gets_no_password(server):
    async def go():
        async with Box() as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            _start_again()
            far.tried.clear()
            far.host_key = asyncssh.generate_private_key("ssh-ed25519")
            await far.restart()
            computer = await line.get(now.computer)
            assert not await computer.hello()
            assert computer.problem == "sign_in"
            again, asked = await _meet(computers_db.get(now.computer)["ssh"], now.computer)
            assert (again.problem["code"], asked, far.tried) == ("changed", [], [])

    asyncio.run(go())


def test_a_key_the_own_settings_know_is_believed_and_another_one_is_not(server, _fresh):
    async def go():
        async with Box() as far:
            told = far.host_key.export_public_key().decode().strip()
            (_fresh / "known_hosts").write_text(f"[127.0.0.1]:{far.port} {told}\n")
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", password = _typed())
            assert now.state == "done" and [one["kind"] for one in asked] == ["password"]
            other = asyncssh.generate_private_key("ssh-ed25519").export_public_key().decode().strip()
            (_fresh / "known_hosts").write_text(f"[127.0.0.1]:{far.port} {other}\n")
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}")
            assert (now.problem["code"], asked) == ("changed", [])

    asyncio.run(go())


def test_no_to_the_fingerprint_sends_nothing(server):
    async def go():
        async with Box() as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = {"yes": False})
            assert (now.problem["code"], far.tried) == ("cancelled", [])

    asyncio.run(go())
    assert computers_db.list_all() == []


def test_three_wrong_passwords_are_enough(server):
    async def go():
        async with Box() as far:
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed("wrong"))
            assert (now.problem["code"], len(asked), len(far.tried)) == ("denied", 4, 3)

    asyncio.run(go())


def test_the_name_is_asked_for_when_nothing_says_it(server):
    async def go():
        async with Box() as far:
            now, asked = await _meet(f"127.0.0.1:{far.port}", user = {"value": "ada"}, host = YES, password = _typed())
            assert now.state == "done" and [one["kind"] for one in asked] == ["user", "host", "password"]
            assert computers_db.get(now.computer)["ssh"]["user"] == "ada"

    asyncio.run(go())


def test_a_code_from_the_phone(server):
    async def go():
        async with Box(password = None, code = "314159") as far:
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, code = {"values": ["314159"]})
            assert now.state == "done"
            assert asked[1]["prompts"] == [{"text": "Code: ", "hidden": True}]
            assert "Look at your phone." in asked[1]["text"]

    asyncio.run(go())


def test_a_key_behind_a_passphrase(server, _fresh):
    key = asyncssh.generate_private_key("ssh-ed25519")
    key.write_private_key(str(_fresh / "id_ed25519"), passphrase = "correct horse", rounds = 1)

    async def go():
        async with Box(password = None, keys = [_data(key)]) as far:
            now, asked = await _meet(
                f"ada@127.0.0.1:{far.port}", host = YES, phrase = [{"value": "wrong"}, {"value": "correct horse"}])
            assert now.state == "done"
            assert [(one["kind"], one.get("wrong")) for one in asked] == [("host", None), ("phrase", False), ("phrase", True)]
            assert asked[1]["file"] == "id_ed25519"

    asyncio.run(go())


def test_an_own_key_needs_no_question(server, _fresh):
    key = asyncssh.generate_private_key("ssh-ed25519")
    key.write_private_key(str(_fresh / "id_ed25519"))

    async def go():
        async with Box(keys = [_data(key)]) as far:
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", host = YES)
            assert now.state == "done" and [one["kind"] for one in asked] == ["host"]
            assert far.keys == {_data(key)}, "no second key is left where one already works"

    asyncio.run(go())


def test_through_another_computer(server, _fresh):
    async def go():
        async with Box(password = "outer-1") as outer, Box(password = "inner-2") as inner:
            (_fresh / "config").write_text(
                f"Host gate\n  HostName 127.0.0.1\n  Port {outer.port}\n  User ada\n"
                f"Host lab\n  HostName 127.0.0.1\n  Port {inner.port}\n  User ada\n  ProxyJump gate\n"
            )
            assert ssh.hosts() == [
                {"host": "gate", "where": f"ada@127.0.0.1:{outer.port}"}, {"host": "lab", "where": f"ada@127.0.0.1:{inner.port}"},
            ]
            now, asked = await _meet("lab", host = YES, password = [_typed("outer-1"), _typed("inner-2")])
            assert (now.state, now.problem) == ("done", None)
            assert [one["kind"] for one in asked] == ["host", "password", "host", "password"]
            assert [one["where"] for one in asked if one["kind"] == "password"] == ["ada@gate", "ada@lab"]
            assert set(outer.led_to) == {("127.0.0.1", inner.port)}

    asyncio.run(go())


def test_an_answer_that_comes_after_the_line_was_cut(server):
    async def go():
        async with Box(patience = 0.6) as far:
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", slowly = 1.2, host = YES, password = _typed())
            assert (now.state, now.problem) == ("done", None)
            assert [one["kind"] for one in asked] == ["host", "password"], "nothing is asked twice"

    asyncio.run(go())


def test_a_server_that_turns_away_after_a_wrong_password(server, monkeypatch):
    monkeypatch.setattr(ssh, "_KNOCK_AGAIN_SECONDS", 0.05)

    async def go():
        async with Box(patience = 1.0) as far:
            far.turn_away = 3
            now, asked = await _meet(
                f"ada@127.0.0.1:{far.port}", host = YES, password = [_typed("wrong"), {**_typed(), "wait": 1.6}])
            assert (now.state, now.problem) == ("done", None)
            assert far.turn_away == 0
            assert [one["kind"] for one in asked] == ["host", "password", "password"]

    asyncio.run(go())


def test_what_cannot_be_reached_says_which_way(server, monkeypatch):
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]

    async def nowhere(*_, **__):
        raise socket.gaierror

    async def go():
        now, _ = await _meet(f"ada@127.0.0.1:{port}")
        assert now.problem["code"] == "unreachable"
        monkeypatch.setattr(asyncssh, "connect", nowhere)
        now, _ = await _meet("ada@nowhere.invalid")
        assert now.problem["code"] == "no_such_host"

    asyncio.run(go())


# --- Afterwards ----------------------------------------------------------------------------------


def test_looking_at_the_list_signs_in_nowhere(server):
    async def go():
        async with Box() as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            assert (await routes._state(now.computer, False))["state"] == "here"
            _start_again()
            visits = far.visits
            assert await routes._state(now.computer, False) == {"state": "asleep", "age": None}
            assert far.visits == visits
            assert (await routes._state(now.computer, True))["state"] == "here"

    asyncio.run(go())


def test_removing_it_cleans_up_over_there(server):
    async def go():
        async with Box() as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            assert len(far.keys) == 1
            # Also when the line has to be opened again for it.
            _start_again()
            await ssh.leave(await line.get(now.computer))
            assert (far.keys, devices.list_all(), ssh.saved_key(now.computer)) == (set(), [], None)

    asyncio.run(go())


def test_removed_over_there_is_gone_here_until_somebody_signs_in(server):
    async def go():
        async with Box() as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            devices.remove(now.computer)
            _start_again()
            computer = await line.get(now.computer)
            assert not await computer.hello()
            assert computer.problem == "not_linked"
            again, _ = await _meet(computers_db.get(now.computer)["ssh"], now.computer)
            assert again.state == "done" and again.computer != now.computer
            assert [row["id"] for row in computers_db.list_all()] == [again.computer]

    asyncio.run(go())


def test_the_door_on_the_loopback_is_for_computers_only(server):
    async def go(level, **headers):
        key = box.new_key()
        device = devices.add(subject = "unsloth", name = "Desk", model = "", platform = "windows", level = level, key = key)
        answer = await line.ask(f"http://127.0.0.1:{server}", bytes.fromhex(device["id"]), key, "GET", "/api/linked/hello")
        return answer.status

    assert asyncio.run(go(access.ALL)) == 200
    with pytest.raises((line.NotLinked, line.Unreachable, line.CutOff, httpx.HTTPError)):
        asyncio.run(go("full"))

    async def phone(target):
        told = door.open_door("Pixel", "Android 16", None, "full", "Google Pixel 9")
        kept = devices.get(told["id"])
        assert (kept["level"], kept["name"], kept["model"], kept["lastRoute"]) == ("full", "Pixel", "Google Pixel 9", "ssh")
        address, key = f"http://127.0.0.1:{told['port']}", base64.urlsafe_b64decode(told["key"] + "=")
        return (await line.ask(address, bytes.fromhex(told["id"]), key, "GET", target)).status

    # Let in by whoever signed in over SSH, and still no more than a phone.
    assert asyncio.run(phone("/api/linked/me")) == 200
    assert asyncio.run(phone("/api/settings")) == 403
    # What a proxy passed on was not signed in to here.
    passed = httpx.post(f"http://127.0.0.1:{server}/b/1", content = b"x", headers = {"x-forwarded-for": "203.0.113.9"})
    assert passed.json()["path"] == "/b/1"


def test_an_idle_connection_is_kept_for_longer_than_a_device_keeps_it():
    """Or a question now and then goes out on a connection that was closed a moment ago, and is lost."""
    import run
    from core.computers import line
    from core.linked_devices.link import KEEP_IDLE_SECONDS

    assert "timeout_keep_alive = KEEP_IDLE_SECONDS" in Path(run.__file__).read_text(encoding = "utf-8")
    kept = re.search(r"keepalive_expiry = (\d+)", Path(line.__file__).read_text(encoding = "utf-8"))
    assert KEEP_IDLE_SECONDS > int(kept[1])


def test_the_server_stays_as_long_as_somebody_needs_it(monkeypatch):
    stopped = []
    monkeypatch.setattr(door, "_stop_own", lambda: stopped.append(1))

    def add(level):
        return devices.add(subject = "unsloth", name = "x", model = "", platform = "", level = level, key = box.new_key())["id"]

    desk, phone, tablet = add(access.ALL), add("full"), add("full")
    door.close_door(phone)
    assert not stopped
    door.close_door(desk)
    assert stopped, "it was there for the computer"
    stopped.clear()
    door.close_door(add("full"))
    assert not stopped, "the tablet may need it"
    door.close_door(tablet)
    assert stopped


def test_keys_are_handed_over_and_never_told_back(monkeypatch):
    from core import github_account
    from storage import credential_secrets, providers_db

    asked = []
    monkeypatch.setattr(github_account, "connect_token", asked.append)
    first = {"kind": "openrouter", "name": "OpenRouter", "key": "sk-or-1", "models": ["a/b"], "known": ["a/b", "c/d"]}
    own = {"kind": "custom", "name": "Shed", "base": "https://models.example/v1", "key": "k2", "models": ["m"], "anthropic": True}
    told = door.give({"keys": [first, own], "github": "ghp_0123456789012345678901"})
    assert asked == ["ghp_0123456789012345678901"]
    assert "sk-or-1" not in json.dumps(told) and "k2" not in json.dumps(told)
    assert [(one["kind"], one["models"]) for one in told["keys"]] == [("openrouter", ["a/b"]), ("custom", ["m"])]
    kept = {one["provider_type"]: one for one in providers_db.list_providers()}
    assert kept["custom"]["api_type"] == "messages"
    assert credential_secrets.get_provider_api_key(kept["openrouter"]["id"]) == "sk-or-1"
    # The same place again is the same connection, with its new key and models.
    again = door.give({"keys": [{**first, "key": "sk-or-2", "models": ["c/d"]}]})
    assert len(again["keys"]) == 2 and again["keys"][0]["models"] == ["c/d"]
    assert credential_secrets.get_provider_api_key(kept["openrouter"]["id"]) == "sk-or-2"
    for wrong in ({"kind": "nobody", "models": ["a"]}, {**first, "models": []}, {**own, "base": "file:///etc/passwd"}):
        with pytest.raises(Exception):
            door.give({"keys": [wrong]})
    assert len(door.had()["keys"]) == 2
    # Taken back: the connection goes, and its key with it.
    gone = kept["openrouter"]["id"]
    assert [one["name"] for one in door.give({"drop": [gone]})["keys"]] == ["Shed"]
    assert credential_secrets.get_provider_api_key(gone) is None
    # GitHub is signed out only when that is said, not by leaving it out.
    monkeypatch.setattr(github_account, "disconnect", lambda: asked.append(None))
    door.give({})
    assert len(asked) == 1
    door.give({"github": ""})
    assert asked[1:] == [None]


def test_what_comes_through_that_door_knows_its_app(monkeypatch):
    monkeypatch.setattr("auth.authentication.create_access_token", lambda subject, _left, **_how: f"for-{subject}")
    app = FastAPI()
    app.state.answer = 42
    app.add_middleware(loopback.LoopbackDoor)

    @app.get("/api/health")
    async def health(request: Request):
        return {"answer": request.app.state.answer, "from": request.scope["state"][gate.DEVICE_STATE]["name"]}

    made = uvicorn.Server(uvicorn.Config(app, host = "127.0.0.1", port = 0, log_level = "error"))
    key = box.new_key()
    device = devices.add(subject = "unsloth", name = "Desk", model = "", platform = "windows", level = access.ALL, key = key)

    async def go():
        serving = asyncio.ensure_future(made.serve())
        while not made.started:
            await asyncio.sleep(0.01)
        port = made.servers[0].sockets[0].getsockname()[1]
        answer = await line.ask(f"http://127.0.0.1:{port}", bytes.fromhex(device["id"]), key, "GET", "/api/health")
        told = (answer.status, await answer.json())
        made.should_exit = True
        await serving
        return told

    assert asyncio.run(go()) == (200, {"answer": 42, "from": "Desk"})


# --- Setting Taude up there ----------------------------------------------------------------------


def _pretend_files(monkeypatch, tmp_path):
    def fetched(_far, tell):
        tell(40)
        return b"uv"

    def packed(_folder):
        path = tmp_path / "unsloth-1.0-py3-none-any.whl"
        path.write_bytes(b"wheel" * 40000)
        return path

    monkeypatch.setattr(ssh_setup, "_fetch_uv", fetched)
    monkeypatch.setattr(ssh_setup, "make_wheel", packed)


def test_taude_is_set_up_after_a_yes(server, monkeypatch, tmp_path):
    _pretend_files(monkeypatch, tmp_path)

    async def go():
        async with Box(taude = False) as far:
            now, asked = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed(), setup = YES)
            assert (now.state, now.problem) == ("done", None)
            assert {k: asked[-1][k] for k in ("kind", "system", "gpu", "freeGb")} == {
                "kind": "setup", "system": "Debian 13", "gpu": "RTX 6000", "freeGb": 50,
            }
            assert [(one["id"], one["state"]) for one in now.steps] == [(step, "done") for step in ssh_setup.STEPS]
            assert far.files == {"uv.tar.gz": b"uv", "unsloth-1.0-py3-none-any.whl": b"wheel" * 40000}
            begun = next(at for at, text in enumerate(far.scripts) if f": > /home/ada/.taude/studio/{ssh.UNFINISHED}" in text)
            ended = next(at for at, text in enumerate(far.scripts) if f"rm -f /home/ada/.taude/studio/{ssh.UNFINISHED}" in text)
            opened = next(at for at, text in enumerate(far.scripts) if "-m studio.door open" in text)
            assert begun < ended < opened
            assert not any("sudo" in text for text in far.scripts)

    asyncio.run(go())


def test_an_older_one_is_brought_up_to_date(server, monkeypatch, tmp_path):
    _pretend_files(monkeypatch, tmp_path)
    monkeypatch.setitem(THERE, "version", "0.0.9")

    def stops():
        THERE["version"] = TAUDE_VERSION
        return {"stopped": True}

    async def go():
        async with Box(stops = stops) as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            assert await routes.state(now.computer, _owner = "me") == {"state": "here", "age": "older"}
            place = {name: value for name, value in computers_db.get(now.computer)["ssh"].items() if name != "there"}
            far.scripts.clear()
            again, asked = await _meet(place, now.computer, update = True)
            assert (again.state, again.problem, asked, again.computer) == ("done", None, [], now.computer)
            assert "unsloth-1.0-py3-none-any.whl" in far.files
            # It works on until the new one is there, and only then starts again.
            order = [next(at for at, text in enumerate(far.scripts) if word in text) for word in (
                "--reinstall-package", "-m studio.door stop", "-m studio.door open")]
            assert order == sorted(order)
            assert await routes.state(now.computer, _owner = "me") == {"state": "here", "age": "same"}
            # One that is as new, or newer, is left alone.
            with pytest.raises(HTTPException) as refused:
                await routes.ssh_start(routes.SshRequest(computer = now.computer, update = True), _owner = "me")
            assert refused.value.status_code == 409

    asyncio.run(go())


def test_who_asks_for_it_during_an_update_waits_and_starts_no_second_server(server, monkeypatch, tmp_path):
    _pretend_files(monkeypatch, tmp_path)
    monkeypatch.setitem(THERE, "version", "0.0.9")
    stopping = threading.Event()

    def stops():
        stopping.set()
        time.sleep(0.5)
        return {"stopped": True}

    async def go():
        async with Box(stops = stops) as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            place = {name: value for name, value in computers_db.get(now.computer)["ssh"].items() if name != "there"}
            computer = await line.get(now.computer)
            far.scripts.clear()

            async def knock():
                await asyncio.to_thread(stopping.wait, 20)
                # Its server is gone for a moment, which the window notices at once.
                return await ssh.address_of(computer, again = True)

            (again, _), address = await asyncio.gather(_meet(place, now.computer, update = True), knock())
            assert (again.state, again.problem) == ("done", None)
            assert address == ssh._tunnels[now.computer].address
            assert sum("-m studio.door open" in text for text in far.scripts) == 1

    asyncio.run(go())


def test_an_update_goes_on_when_its_window_is_opened_again(server, monkeypatch, tmp_path):
    _pretend_files(monkeypatch, tmp_path)
    monkeypatch.setitem(THERE, "version", "0.0.9")

    async def go():
        async with Box(stops = lambda: time.sleep(0.5) or {"stopped": True}) as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            await (await line.get(now.computer)).hello()
            asked = routes.SshRequest(computer = now.computer, update = True)
            await routes.ssh_start(asked, _owner = "me")
            going = ssh_session.current
            await routes.ssh_start(asked, _owner = "me")
            assert ssh_session.current is going
            while not going.over:
                await asyncio.sleep(0.02)
            assert going.problem is None
            assert sum("-m studio.door stop" in text for text in far.scripts) == 1

    asyncio.run(go())


def test_a_server_somebody_started_by_hand_is_theirs_to_restart(server, monkeypatch, tmp_path):
    _pretend_files(monkeypatch, tmp_path)
    monkeypatch.setitem(THERE, "version", "")

    async def go():
        async with Box(stops = lambda: {"stopped": False}) as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed())
            place = {name: value for name, value in computers_db.get(now.computer)["ssh"].items() if name != "there"}
            again, _ = await _meet(place, now.computer, update = True)
            assert again.problem["code"] == "restart_there"
            assert await (await line.get(now.computer)).hello()

    asyncio.run(go())


def test_the_door_starts_nothing_in_the_middle_of_an_update(tmp_path, monkeypatch):
    monkeypatch.setattr(door, "_root", lambda: tmp_path)
    monkeypatch.setattr(door, "running", lambda: None)
    started = []
    monkeypatch.setattr(door, "_start", lambda: started.append(1) or 4711)
    # What set-up.sh looks like from outside: a program with that name among its words.
    work = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(60)", "/h/set-up.sh"])
    try:
        (tmp_path / "set-up.pid").write_text(f"{work.pid}\n", encoding = "utf-8")
        with pytest.raises(RuntimeError, match = "An update is in progress"):
            door.open_door("Pixel", "Android 16", "0011")
        assert not started
    finally:
        work.kill()
        work.wait()
    # It broke off, so nobody is at it any more.
    assert door.open_door("Pixel", "Android 16", "0011")["gone"] is True
    assert started == [1]


def test_a_machine_that_starts_wakes_its_server_only_for_somebody(tmp_path, monkeypatch):
    linked: list = []
    monkeypatch.setattr("storage.linked_devices_db.list_all", lambda: linked)
    monkeypatch.setattr(door, "_root", lambda: tmp_path)
    monkeypatch.setattr(door, "running", lambda: None)
    monkeypatch.setattr(door, "_being_set_up", lambda: False)
    monkeypatch.setattr(door, "_start", lambda: 4711)
    assert door.wake() == {"port": None}
    linked.append({"id": "0011"})
    assert door.wake() == {"port": 4711}
    # The phone was quicker.
    monkeypatch.setattr(door, "running", lambda: 4712)
    assert door.wake() == {"port": 4712}


_SLOW_SERVER = """
import sys, time
from http.server import BaseHTTPRequestHandler, HTTPServer
class Health(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200); self.end_headers()
    def log_message(self, *_): pass
time.sleep(1.5)
HTTPServer(("127.0.0.1", int(sys.argv[2])), Health).serve_forever()
"""


@pytest.fixture
def slow_server(tmp_path, monkeypatch):
    """A server that needs a moment until it answers. Gives the ports of all that were started."""
    ports = []

    def command(port):
        ports.append(port)
        return [sys.executable, "-c", _SLOW_SERVER, "studio", str(port)]

    monkeypatch.setattr(door, "_root", lambda: tmp_path)
    monkeypatch.setattr(door, "_command", command)
    monkeypatch.setattr(door, "running", lambda: next((port for port in ports if door._answers(port)), None))
    yield ports
    door._stop_own()


def test_two_who_come_at_once_get_the_same_server(slow_server):
    from concurrent.futures import ThreadPoolExecutor

    with ThreadPoolExecutor(3) as pool:
        told = list(pool.map(lambda _: door.open_door("Pixel", "Android 16", "0011"), range(3)))
    assert len(slow_server) == 1 and {one["port"] for one in told} == set(slow_server)


def test_whoever_comes_after_a_cut_line_waits_for_the_server_on_its_way(slow_server):
    server, port = door._launch()
    assert door.open_door("Pixel", "Android 16", "0011")["port"] == port and slow_server == [port]
    assert door.stop() == {"stopped": True} and not server.is_running()
    # An update may come before it answers at all.
    late, _ = door._launch()
    assert door.stop() == {"stopped": True} and not late.is_running()


def test_a_server_that_does_not_start_says_why(slow_server, monkeypatch):
    monkeypatch.setattr(door, "_command", lambda _port: [sys.executable, "-c", "raise SystemExit('no room')", "studio"])
    with pytest.raises(RuntimeError, match = "no room"):
        door.open_door("Pixel", "Android 16", "0011")
    assert not (door._root() / door._OWN).exists()


def test_the_door_stops_only_its_own_server(tmp_path, monkeypatch):
    root = tmp_path / "home"
    root.mkdir(exist_ok = True)
    monkeypatch.setattr(door, "_root", lambda: root)
    # The words a server has in its command line.
    other = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(60)", "studio"])
    try:
        monkeypatch.setattr(door, "running", lambda: 4711 if other.poll() is None else None)
        assert door.stop() == {"stopped": False}
        (root / door._OWN).write_text(json.dumps({"pid": other.pid, "port": 4712}), encoding = "utf-8")
        assert door.stop() == {"stopped": False} and other.poll() is None
        (root / door._OWN).write_text(json.dumps({"pid": other.pid, "port": 4711}), encoding = "utf-8")
        assert door.stop() == {"stopped": True} and other.wait(5) is not None
        assert not (root / door._OWN).exists()
        assert door.stop() == {"stopped": True}
    finally:
        other.kill()


@pytest.mark.parametrize("there, here, word", [
    ("0.1.0", "0.1.0", "same"), ("0.1", "0.1.0", "same"), ("0.1.0", "0.2.0", "older"), ("0.10.0", "0.9.9", "newer"),
    ("1.0.0-beta", "1.0.0", "same"), (None, "0.1.0", "older"), ("", "0.1.0", "older"), ({"a": 1}, "0.1.0", "older"), ("0.1.0", "", "newer"),
])
def test_which_of_two_is_older(there, here, word):
    assert age(there, here) == word


def test_every_greeting_says_the_version():
    assert link.told_to_device()["version"] == TAUDE_VERSION
    # The phone app is built with the number in this file, so the form of its line must stay.
    text = (Path(__file__).resolve().parents[1] / "utils" / "taude_version.py").read_text(encoding = "utf-8")
    assert re.search(r'TAUDE_VERSION = "(\d+)\.(\d+)\.(\d+)"', text)


def test_no_to_setting_it_up_changes_nothing(server, monkeypatch, tmp_path):
    _pretend_files(monkeypatch, tmp_path)

    async def go():
        async with Box(taude = False) as far:
            now, _ = await _meet(f"ada@127.0.0.1:{far.port}", host = YES, password = _typed(), setup = {"yes": False})
            assert now.problem["code"] == "cancelled"
            assert (far.files, far.keys, len(far.scripts)) == ({}, set(), 1)

    asyncio.run(go())


@pytest.mark.parametrize("there, word", [
    ({}, None),
    ({"machine": "aarch64"}, None),
    ({"system": "Darwin", "machine": "arm64", "libc": ""}, None),
    ({"windows": True, "system": "Windows"}, "windows_by_hand"),
    ({"system": "FreeBSD"}, "other_system"),
    ({"machine": "riscv64"}, "other_system"),
    ({"libc": ""}, "other_system"),
    ({"libc": "glibc 2.17"}, "old_system"),
    ({"free_kb": 900 * 1024}, "no_room"),
])
def test_where_it_cannot_be_set_up(there, word):
    usual = {"system": "Linux", "machine": "x86_64", "libc": "glibc 2.36", "free_kb": 50 << 20}
    assert ssh_setup.why_not(ssh.Far(None, **{**usual, **there})) == word


def test_the_installer_is_the_same_as_in_install_sh():
    text = (Path(__file__).resolve().parents[3] / "install.sh").read_text(encoding = "utf-8")
    pinned = re.search(r'UV_PINNED_VERSION="?([0-9.]+)', text)
    assert pinned and pinned[1] == ssh_setup.UV_VERSION
    for name, digest in ssh_setup.UV_FILES.values():
        assert f"{name} {digest}" in text


def test_a_changed_installer_is_refused(monkeypatch):
    class Reply:
        headers = {"content-length": "4"}

        def __enter__(self):
            return self

        def __exit__(self, *_):
            return False

        def raise_for_status(self):
            pass

        def iter_bytes(self, _size):
            yield b"evil"

    monkeypatch.setattr(httpx, "stream", lambda *_, **__: Reply())
    parts = []
    with pytest.raises(ssh.Failed) as caught:
        ssh_setup._fetch_uv(ssh.Far(None, system = "Linux", machine = "x86_64"), parts.append)
    assert (caught.value.code, parts) == ("failed", [100])


def test_the_package_is_put_together_again_without_the_window(monkeypatch, tmp_path):
    site, out = tmp_path / "site", tmp_path / "out"
    info = site / "unsloth-9.9.dist-info"
    info.mkdir(parents = True)
    out.mkdir()
    (info / "METADATA").write_text("Metadata-Version: 2.1\nName: unsloth\nVersion: 9.9\n")
    (info / "WHEEL").write_text("Wheel-Version: 1.0\nGenerator: x\nRoot-Is-Purelib: true\nTag: py3-none-any\n")
    names = [f"studio/part_{at}.py" for at in range(120)] + ["studio/frontend/dist/index.html", "../../Scripts/unsloth.exe"]
    for name in names[:-1]:
        path = site / name
        path.parent.mkdir(parents = True, exist_ok = True)
        path.write_text(name)
    written = [*names, "unsloth-9.9.dist-info/METADATA", "unsloth-9.9.dist-info/WHEEL", "unsloth-9.9.dist-info/RECORD"]
    (info / "RECORD").write_text("".join(f"{name},,\n" for name in written))
    monkeypatch.setattr(metadata, "distribution", lambda _name: metadata.PathDistribution(info))
    wheel = ssh_setup.make_wheel(out)
    assert wheel.name == "unsloth-9.9-py3-none-any.whl"
    with zipfile.ZipFile(wheel) as packed:
        inside = set(packed.namelist())
        assert inside == {*names[:-2], *(f"unsloth-9.9.dist-info/{one}" for one in ("METADATA", "WHEEL", "RECORD"))}
        record = packed.read("unsloth-9.9.dist-info/RECORD").decode().splitlines()
        assert len(record) == len(inside)
        assert "unsloth-9.9.dist-info/RECORD,," in record
    (info / "direct_url.json").write_text('{"url": "file:///x", "dir_info": {"editable": true}}')
    with pytest.raises(ssh.Failed):
        ssh_setup.make_wheel(out)


# --- What the shell over there is told -----------------------------------------------------------


@pytest.mark.skipif(shutil.which("sh") is None, reason = "needs a shell")
def test_the_lines_for_the_shell_do_what_they_say(tmp_path):
    home = tmp_path / "ada's home"
    home.mkdir()

    class Local(ssh.Far):
        async def script(self, text, *, timeout = 60, hear = None):
            done = subprocess.run(
                ["sh", "-s"], input = text.encode(), capture_output = True, timeout = 60,
                env = {**os.environ, "HOME": home.as_posix()},
            )
            return done.returncode, done.stdout.decode()

    far, key = Local(None), asyncssh.generate_private_key("ssh-ed25519")
    keys = home / ".ssh" / "authorized_keys"

    async def go():
        assert await ssh.leave_key(far, key)
        [row] = keys.read_text().splitlines()
        assert row.endswith(f"ssh-ed25519 {_data(key)} taude") and row.startswith("no-agent-forwarding")
        # The person's own last line may lack its end.
        keys.write_bytes(b"# mine\nssh-ed25519 AAAAmine ada@laptop")
        assert await ssh.leave_key(far, key)
        assert keys.read_text().splitlines()[:2] == ["# mine", "ssh-ed25519 AAAAmine ada@laptop"]
        assert len(keys.read_text().splitlines()) == 3
        await ssh.take_key(far, key)
        assert keys.read_text() == "# mine\nssh-ed25519 AAAAmine ada@laptop\n"
        assert [one.name for one in keys.parent.iterdir()] == ["authorized_keys"]
        _, said = await far.script(ssh._LOOK)
        told = dict(re.findall(r"^@taude-([a-z]+)=(.*)$", said, re.MULTILINE))
        assert told["home"].endswith("/.taude/studio") and "python" not in told
        assert told["free"].isdigit()

        python = home / ".taude" / "studio" / "unsloth_studio" / "bin" / "python"
        python.parent.mkdir(parents = True)
        python.write_bytes(b"#!/bin/sh\nexit 0\n")
        python.chmod(0o755)
        assert "@taude-python=" in (await far.script(ssh._LOOK))[1]
        (home / ".taude" / "studio" / ssh.UNFINISHED).touch()
        assert "@taude-python=" not in (await far.script(ssh._LOOK))[1]

    asyncio.run(go())


# --- What a person types -------------------------------------------------------------------------


@pytest.mark.parametrize("typed, host, user, port", [
    ("box", "box", None, None),
    (" ada@box ", "box", "ada", None),
    ("ada@box:2222", "box", "ada", 2222),
    ("ssh ada@box -p 2222", "box", "ada", 2222),
    ("ssh -p 2222 ada@box", "box", "ada", 2222),
    ("ssh://ada@box:2222/", "box", "ada", 2222),
    ("ada@corp@box", "box", "ada@corp", None),
    ("ada@[fe80::1]:22", "fe80::1", "ada", 22),
    ("2001:db8::7", "2001:db8::7", None, None),
])
def test_an_address_in_any_of_its_forms(typed, host, user, port):
    place = ssh.place_of(typed)
    assert (place["host"], place["user"], place["port"]) == (host, user, port)


@pytest.mark.parametrize("typed", [
    "", "ada@", "box:0", "box:99999", "-oProxyCommand=calc", "ada@-oProxyCommand=calc", "box; rm x", "ssh -L 1:a:2 box",
    "ssh box ls",
])
def test_what_is_no_address(typed):
    with pytest.raises(ssh.Failed) as caught:
        ssh.place_of(typed)
    assert caught.value.code == "bad_address"


def test_the_names_from_the_settings(_fresh):
    (_fresh / "more.d").mkdir()
    (_fresh / "more.d" / "work").write_text("Host rig\n  HostName %h.example.org\n  Port 22\n")
    (_fresh / "config").write_text(
        "Include more.d/*\n# a note\nHost *\n  User nobody\nHost gpu \"attic pc\" *.lab !x\n  HostName=10.0.0.7\n  User ada\n  Port 2200\n"
        "Host github.com\n  User git\nMatch user root\n  HostName wrong\n"
    )
    listed = {one["host"]: one["where"] for one in ssh.hosts()}
    assert listed["rig"] == "rig.example.org"
    assert listed["gpu"] == "ada@10.0.0.7:2200"
    assert "github.com" not in listed and not any("*" in name or "!" in name for name in listed)


def test_an_answer_with_a_password_is_not_written_anywhere():
    said = routes.SshAnswer(question = 1, value = PASSWORD, values = [PASSWORD])
    assert PASSWORD not in repr(said)
    known = ssh.Known(passwords = {"ada@box": PASSWORD})
    assert PASSWORD not in repr(known)
