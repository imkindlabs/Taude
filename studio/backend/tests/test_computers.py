# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Using another computer: linking, the way there, and the window that shows it. Both ends are real and
talk over this computer's own loopback."""

import asyncio
import base64
import json
import socket
import threading
import time
from types import SimpleNamespace

import httpx
import pytest
import uvicorn
from fastapi import FastAPI

from core.computers import line
from core.linked_devices import access, gate, link, pairing
from routes import computers as routes
from routes import linked_devices as linked_routes
from storage import computers_db
from storage import linked_devices_db as devices


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    for store in (devices, computers_db):
        store.reset_for_tests()
    pairing.end()
    line._known.clear()
    monkeypatch.setattr(link, "computer_name", lambda: "Study")
    yield
    pairing.end()
    line._known.clear()
    for store in (devices, computers_db):
        store.reset_for_tests()


async def _there(scope, receive, send):
    """Stands in for the other computer's app."""
    path = scope["path"]
    if path == "/api/linked/hello":
        body = json.dumps({"computer": "Study", "addresses": [], "platform": "linux"}).encode()
        await send({"type": "http.response.start", "status": 200, "headers": [(b"content-type", b"application/json")]})
        await send({"type": "http.response.body", "body": body})
        return
    if path == "/api/drip":
        await send({"type": "http.response.start", "status": 200, "headers": [(b"content-type", b"text/event-stream")]})
        for word in (b"one ", b"two ", b"three"):
            await send({"type": "http.response.body", "body": word, "more_body": True})
            await asyncio.sleep(0.15)
        await send({"type": "http.response.body", "body": b""})
        return
    if path == "/api/breaks":
        await send({"type": "http.response.start", "status": 200, "headers": [(b"content-type", b"text/plain")]})
        await send({"type": "http.response.body", "body": b"half", "more_body": True})
        raise RuntimeError("on purpose")
    body = b""
    while (message := await receive())["type"] == "http.request":
        body += message["body"]
        if not message["more_body"]:
            break
    told = {
        "path": path, "query": scope["query_string"].decode(), "method": scope["method"], "size": len(body),
        "headers": {k.decode(): v.decode("latin-1") for k, v in scope["headers"]},
    }
    headers = [
        (b"content-type", b"application/json"), (b"x-unsloth-run", b"7"), (b"set-cookie", b"a=b"),
        (b"access-control-allow-origin", b"*"),
    ]
    await send({"type": "http.response.start", "status": 201, "headers": headers})
    await send({"type": "http.response.body", "body": json.dumps(told).encode()})


@pytest.fixture
def study(monkeypatch):
    """The other computer, on a free port."""
    monkeypatch.setattr("auth.authentication.create_access_token", lambda subject, _left, **_how: f"for-{subject}")
    monkeypatch.setattr(link, "told_to_device", lambda: {"computer": "Study", "addresses": []})
    server = uvicorn.Server(uvicorn.Config(gate.DeviceGate(_there), host = "127.0.0.1", port = 0, log_level = "error", lifespan = "off"))
    sock = socket.socket()
    sock.bind(("127.0.0.1", 0))
    thread = threading.Thread(target = lambda: server.run(sockets = [sock]), daemon = True)
    thread.start()
    while not server.started:
        time.sleep(0.01)
    yield f"http://127.0.0.1:{sock.getsockname()[1]}"
    server.should_exit = True
    thread.join(5)


async def _linked(address, level = "all"):
    code = pairing.begin(level, "taude").code
    told = await line.link([address], pairing.shown_code(code).lower(), name = "Desk", platform = "windows")
    row = routes.keep(told, [address])
    computer = await line.get(row["id"])
    assert computer is not None
    return computer


def test_a_computer_is_linked_by_its_code_and_answers(study):
    async def go():
        computer = await _linked(study)
        assert await computer.hello()
        answer = await computer.call("GET", "/api/chat/threads?limit=2", headers = {"x-unsloth-timezone": "UTC", "authorization": "Bearer mine"})
        told = await answer.json()
        assert (answer.status, told["path"], told["query"]) == (201, "/api/chat/threads", "limit=2")
        # Our own sign-in means nothing over there; the gate signs in as the person who linked us.
        assert told["headers"]["authorization"] == "Bearer for-taude"
        assert told["headers"]["x-unsloth-timezone"] == "UTC"
        assert answer.headers["x-unsloth-run"] == "7"
        assert not {"set-cookie", "access-control-allow-origin"} & set(answer.headers)
        return computer

    computer = asyncio.run(go())
    [device] = devices.list_all()
    assert (device["id"], device["name"], device["level"]) == (computer.id, "Desk", "all")
    assert computers_db.get(computer.id)["name"] == "Study"
    assert computers_db.key_of(computer.id) == devices.key_of(device["id"])


def test_a_code_for_a_phone_is_no_yes_to_everything(study):
    async def go():
        with pytest.raises(line.WrongCode):
            await _linked(study, "full")
        with pytest.raises(line.NotLinked):
            await line.link([study], "AAAA AAAA AAAA AAAA", name = "Desk", platform = "mac")
        with pytest.raises(line.Unreachable):
            await line.link(["http://127.0.0.1:9"], "AAAA AAAA AAAA AAAA", name = "Desk", platform = "mac")

    asyncio.run(go())
    assert devices.list_all() == []


def test_what_a_linked_computer_may_ask_for():
    for path in ("/api/chat/threads", "/v1/chat/completions", "/api/hub/models/unsloth%2FQwen", "/api/linked/hello", "/api/linked/me"):
        assert access.may("all", "POST", path), path
    for path in (
        "/api/auth/api-keys", "/api/%61uth/login", "/api/linked-devices/code", "/api/linked/turn", "/api/computers",
        "/far/0011223344556677/api/chat/threads", "/", "/p/x", "/api/auth",
    ):
        assert not access.may("all", "POST", path), path
    # A phone never gets there by asking for what a computer may.
    assert not access.may("full", "GET", "/api/linked/hello")


def test_words_come_as_they_are_written_and_a_broken_answer_is_noticed(study):
    async def go():
        computer = await _linked(study)
        answer = await computer.call("GET", "/api/drip")
        began, pieces = time.monotonic(), []
        async for piece in answer.pieces:
            pieces.append((time.monotonic() - began, piece))
        await answer.close()
        assert b"".join(p for _, p in pieces) == b"one two three"
        assert pieces[0][0] < 0.1 < pieces[-1][0]
        broken = await computer.call("GET", "/api/breaks")
        with pytest.raises(line.CutOff):
            await broken.read()

    asyncio.run(go())


def test_a_computer_that_moved_is_found_and_one_that_left_is_not(study):
    async def go():
        computer = await _linked(study)
        computer.good = "http://127.0.0.1:9"
        computer.addresses = ["http://127.0.0.1:9", study]

        async def message():
            yield b"hello"

        # It surely never left, so it goes to the address that works.
        answer = await computer.call("POST", "/api/say", body = message())
        assert (await answer.json())["size"] == 5
        assert computer.good == study
        computer.clock = 60 * 60 * 1000
        assert not (computer._told_at == 0)
        computer._told_at = 0
        assert await computer.hello() and abs(computer.clock) < 5000
        devices.remove(computer.id)
        computer.good = None
        assert not await computer.hello()
        assert computer.problem == "not_linked"
        computer.addresses = ["http://127.0.0.1:9"]
        assert not await computer.hello()
        assert computer.problem == "unreachable"

    asyncio.run(go())


def _window(monkeypatch, *, owner = True):
    from auth import authentication
    from fastapi import HTTPException

    async def subject(_credentials):
        if not owner:
            raise HTTPException(status_code = 401, detail = "no")
        return "taude"

    async def security(_request):
        return SimpleNamespace(credentials = "jwt", scheme = "Bearer")

    monkeypatch.setattr(authentication, "get_current_subject", subject)
    monkeypatch.setattr(authentication, "security", security)
    monkeypatch.setattr(linked_routes, "is_owner_context", lambda: True)
    app = FastAPI()
    app.include_router(routes.far_router, prefix = "/far")
    return httpx.AsyncClient(transport = httpx.ASGITransport(app = app), base_url = "http://here")


def test_the_window_shows_the_other_computer(study, monkeypatch):
    async def go():
        computer = await _linked(study)
        async with _window(monkeypatch) as window:
            got = await window.get(f"/far/{computer.id}/api/models/unsloth%2FQwen?a=1&b=%20", headers = {"cookie": "c=d"})
            told = got.json()
            assert (got.status_code, told["path"], told["query"]) == (201, "/api/models/unsloth/Qwen", "a=1&b=%20")
            assert "cookie" not in told["headers"] and got.headers["x-unsloth-run"] == "7"
            sent = await window.post(f"/far/{computer.id}/api/say", content = b"x" * 300_000)
            assert sent.json()["size"] == 300_000
            assert (await window.delete(f"/far/{computer.id}/api/auth/api-keys/1")).status_code == 403
            gone = await window.get("/far/0011223344556677/api/x")
            assert (gone.status_code, gone.json()["code"], gone.headers["x-taude-far"]) == (503, "not_linked", "not_linked")
            computer.good, computer.addresses = None, ["http://127.0.0.1:9"]
            off = await window.get(f"/far/{computer.id}/api/x")
            assert (off.status_code, off.json()["code"]) == (503, "unreachable")
            assert off.json()["detail"].startswith("Study can't be reached")

    asyncio.run(go())


def test_only_its_owner_looks_through_the_window(study, monkeypatch):
    async def go():
        computer = await _linked(study)
        async with _window(monkeypatch, owner = False) as window:
            assert (await window.get(f"/far/{computer.id}/api/chat/threads")).status_code == 401
            # A picture's address carries its own ticket, which the other computer checks.
            ticket = f"/far/{computer.id}/api/inference/images/gallery/a.png/file-signed"
            assert (await window.get(ticket)).status_code == 401
            assert (await window.get(ticket + "?token=t")).json()["query"] == "token=t"

    asyncio.run(go())


def test_links_and_addresses_are_read_as_people_type_them():
    read = lambda **told: routes._read_link(routes.LinkRequest(**told))
    text = pairing.link_text("ABCD", ["http://10.0.0.2:8461", "https://x.example"], "My PC")
    assert read(link = f" {text} ") == (["http://10.0.0.2:8461", "https://x.example"], "ABCD")
    assert read(address = "10.0.0.2", code = "AB")[0] == [f"http://10.0.0.2:{port}" for port in link.PORTS]
    assert read(address = "10.0.0.2:99", code = "AB")[0] == ["http://10.0.0.2:99"]
    assert read(address = "https://x.example/", code = "AB")[0] == ["https://x.example"]
    from fastapi import HTTPException

    for wrong in ({}, {"link": "https://x.example/?c=1&a=2"}, {"address": "10.0.0.2"}, {"address": "file:///c", "code": "A"}):
        with pytest.raises(HTTPException):
            read(**wrong)


def test_a_key_with_and_without_padding_is_read():
    key = bytes(range(32))
    row = routes.keep({"id": "00" * 8, "key": pairing.b64(key), "computer": "A", "addresses": ["http://a", 3]}, ["http://b"])
    assert computers_db.key_of(row["id"]) == key
    assert row["addresses"] == ["http://b", "http://a"]
    assert base64.urlsafe_b64encode(key).decode().endswith("=")


# --- Finding one nearby --------------------------------------------------------------------------


@pytest.fixture
def two(study, monkeypatch):
    """Ourselves, and the other computer with its window open too."""
    from core.computers import near as module

    port = int(study.rsplit(":", 1)[1])
    monkeypatch.setattr(module, "_CALL_SECONDS", 0.2)
    # Tests that run at the same time must not hear each other.
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as free:
        free.bind(("", 0))
        monkeypatch.setattr(module, "CALL_PORT", free.getsockname()[1])
    there, here = module.near, module.Near()
    calling = {"addresses": lambda: ["127.0.0.1"]}
    there.open(name = "Study", platform = "linux", door = lambda: port, **calling)
    here.open(name = "Desk\n", platform = "windows", door = lambda: 1, **calling)
    yield here, there
    here.close()
    there.close()


async def _until(what, seconds = 8.0):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if found := what():
            return found
        await asyncio.sleep(0.03)
    raise AssertionError("it never came")


def test_two_windows_find_each_other_and_link_by_the_same_number(two):
    here, there = two

    async def go():
        [found] = await _until(lambda: here.state()["found"])
        assert (found["name"], found["platform"]) == ("Study", "linux")
        assert [one["name"] for one in await _until(lambda: there.state()["found"])] == ["Desk"]
        await here.ask(found["id"], routes.keep)
        guest = await _until(lambda: there.state()["guest"])
        host = await _until(lambda: here.state()["host"]["number"] and here.state()["host"])
        assert guest["number"] == host["number"] and len(host["number"]) == 6
        assert (guest["name"], guest["kind"], guest["state"]) == ("Desk", "computer", "shown")
        there.allow(guest["session"], "watch", "taude")
        await _until(lambda: here.state()["host"]["state"] == "allowed")
        # Not kept before both people said yes.
        assert computers_db.list_all() == []
        here.same(True)
        done = await _until(lambda: here.state()["host"]["state"] == "done" and here.state()["host"])
        computer = await line.get(done["computer"])
        assert computer.name == "Study" and await computer.hello()
        [device] = devices.list_all()
        # A computer gets everything or nothing.
        assert (device["name"], device["level"], device["id"]) == ("Desk", "all", computer.id)

    asyncio.run(go())
    there.close()
    assert len(devices.list_all()) == 1


def test_a_no_on_either_side_leaves_nothing(two):
    here, there = two

    async def asked():
        [found] = await _until(lambda: here.state()["found"])
        await here.ask(found["id"], routes.keep)
        return await _until(lambda: there.state()["guest"])

    async def go():
        guest = await asked()
        there.allow(guest["session"], None, "taude")
        await _until(lambda: here.state()["host"]["state"] == "refused")
        await _until(lambda: there.state()["guest"] is None)
        guest = await asked()
        there.allow(guest["session"], "all", "taude")
        assert len(devices.list_all()) == 1
        here.same(False)
        await _until(lambda: not devices.list_all())

    asyncio.run(go())
    assert computers_db.list_all() == []


def test_somebody_in_between_cannot_make_the_numbers_match(two):
    from core.computers.near import NearError, _Secret

    _, there = two
    mine, other = _Secret(), _Secret()
    said = there.answer({"do": "ask", "commit": mine.commit.hex(), "name": "X"}, dict)
    with pytest.raises(NearError, match = "wrong"):
        there.answer({"do": "show", "session": said["session"], "pub": other.pub.hex(), "nonce": other.nonce.hex()}, dict)
    assert there.state()["guest"] is None
    said = there.answer({"do": "ask", "commit": mine.commit.hex(), "name": "X"}, dict)
    there.answer({"do": "show", "session": said["session"], "pub": mine.pub.hex(), "nonce": mine.nonce.hex()}, dict)
    with pytest.raises(NearError, match = "busy"):
        there.answer({"do": "ask", "commit": other.commit.hex()}, dict)
    with pytest.raises(NearError, match = "wrong"):
        there.answer({"do": "wait", "session": said["session"], "proof": "00"}, dict)
    with pytest.raises(NearError, match = "gone"):
        there.answer({"do": "wait", "session": "00", "proof": "00"}, dict)


def test_a_phone_hears_who_is_there_and_gets_what_the_person_chose(two, study):
    """Every word a phone says, in the order `line/Nearby.kt` says them."""
    from core.computers import near as module

    here, there = two

    async def go():
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as phone:
            phone.bind(("127.0.0.1", 0))
            phone.settimeout(5)
            phone.sendto(b'{"bleep": 1, "kind": "phone"}', ("127.0.0.1", module.CALL_PORT))
            told = json.loads(await asyncio.to_thread(phone.recv, 4096))
        # Both listen on this port here, and the system hands the call to either.
        assert (told["bleep"], told["name"].strip(), told["platform"]) in ((1, "Study", "linux"), (1, "Desk", "windows"))
        await asyncio.sleep(0.3)
        assert [one["name"] for one in there.state()["found"]] == ["Desk"]

        secret = module._Secret()
        async with httpx.AsyncClient() as line_:
            async def say(**words):
                return (await line_.post(study + module.PATH, json = words)).json()

            said = await say(do = "ask", kind = "phone", name = "Pip", model = "Pixel 9", platform = "Android 16", commit = secret.commit.hex())
            number, key = secret.agree(bytes.fromhex(said["pub"]), bytes.fromhex(said["nonce"]), asked = False)
            await say(do = "show", session = said["session"], pub = secret.pub.hex(), nonce = secret.nonce.hex())
            guest = there.state()["guest"]
            assert (guest["kind"], guest["number"], guest["state"]) == ("phone", number, "shown")
            wait = {"do": "wait", "session": said["session"], "proof": module._proof(key, "wait")}
            assert (await say(**wait))["state"] == "shown"
            with pytest.raises(module.NearError, match = "bad"):
                there.allow(said["session"], "all", "taude")
            there.allow(said["session"], "full", "taude")
            kept = module._open(key, (await say(**wait))["sealed"])
            await say(do = "done", session = said["session"], proof = module._proof(key, "done"))
        [device] = devices.list_all()
        assert (device["name"], device["model"], device["level"], device["id"]) == ("Pip", "Pixel 9", "full", kept["id"])
        assert kept["computer"] and "addresses" in kept
        assert len(base64.urlsafe_b64decode(kept["key"] + "==")) == 32

    asyncio.run(go())
    there.close()
    assert len(devices.list_all()) == 1


def test_nobody_answers_while_the_window_is_shut(study):
    async def go():
        async with httpx.AsyncClient() as anyone:
            assert (await anyone.post(study + "/b/near", json = {"do": "ask", "commit": "00" * 32})).status_code == 404

    asyncio.run(go())


def test_the_window_that_nobody_looks_at_shuts(two, monkeypatch):
    from core.computers import near as module

    here, _ = two
    shut = threading.Event()
    here._closed = shut.set
    here._seen_at = time.monotonic() - module._LEFT_SECONDS - 1
    assert shut.wait(5) and not here.is_open()


def test_a_computer_is_reached_over_its_direct_line_too(study, monkeypatch):
    async def go():
        computer = await _linked(study)
        asked = []

        async def door(address):
            asked.append(address)
            return study

        monkeypatch.setattr(line.direct, "door", door)
        await asyncio.to_thread(computer._remember, {"addresses": ["http://10.0.0.9:1"], "direct": "iroh://abc"})
        assert computer.addresses[:2] == ["http://10.0.0.9:1", "iroh://abc"]
        computer.addresses, computer.good = ["iroh://abc"], None
        assert (await computer.call("GET", "/api/x")).status == 201
        assert asked == ["iroh://abc"] and computer.good == study

        async def closed(_address):
            raise TimeoutError

        monkeypatch.setattr(line.direct, "door", closed)
        computer.good = None
        with pytest.raises(line.Unreachable):
            await computer.call("GET", "/api/x")

    asyncio.run(go())
    assert line.places_of({"addresses": ["iroh://x", 5], "direct": "ftp://x"}) == []


def test_a_link_from_another_network_leads_over_the_direct_line(study, monkeypatch):
    async def go():
        code = pairing.begin("all", "taude").code
        text = pairing.link_text(code, ["http://127.0.0.1:1", "iroh://ab12"], "Study")
        places, read = routes._read_link(routes.LinkRequest(link = text))
        assert places == ["http://127.0.0.1:1", "iroh://ab12"]
        asked = []

        async def door(address):
            asked.append(address)
            return study

        monkeypatch.setattr(line.direct, "door", door)
        told = await line.link(places, read, name = "Desk", platform = "windows")
        assert asked == ["iroh://ab12"] and told["computer"] == "Study"

    asyncio.run(go())
