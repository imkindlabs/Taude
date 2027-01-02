# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The line to a linked phone: what it seals, who gets in, and what each level may do."""

import asyncio
import base64
import json
import time
from types import SimpleNamespace

import pytest

from core.linked_devices import access, box, folding, gate, link, pairing, queue, short, turns, view
from routes import linked_devices as linked_routes
from storage import linked_devices_db as devices

ASK_KEY = "735106a538c7ae52724f3121e051b15622c8154029921ee841ce0061d638f125"
ANSWER_KEY = "ee06f6567e61b8ca0e08971f5b94e664e85065f0efc7d46b19cdca40401e6069"
HELLO = "00000016c0d40cbe1f4036615ed010262db4ea57d4b76887e780"
PAIRING = (
    "bea8bad06c66ee44",
    "f8f34a5b348d7a480daedc5b6a2eefb0f111d856aa3e4a2df2d48e6cfce16b18",
)


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    devices.reset_for_tests()
    pairing.end()
    yield
    pairing.end()
    devices.reset_for_tests()


class Phone:
    """The other end of the line, written from the format's description."""

    def __init__(self, device_id: bytes, key: bytes) -> None:
        self.id, self.key = device_id, key
        self.skew = 0

    def ask(self, method, path, body = b"", headers = None, salt = None):
        salt = salt or box.new_salt()
        sealer = box.Sealer(box.ask_key(self.key, salt))
        head = {"t": int(time.time() * 1000) + self.skew, "m": method, "p": path, "h": headers or {}}
        sent = box.ask_header(self.id, salt) + sealer.frame(box.HEAD, json.dumps(head).encode())
        return salt, sent + sealer.data(body) + sealer.frame(box.END)

    def read(self, salt, raw):
        opener = box.Opener(box.answer_key(self.key, salt, raw[: box.SALT_BYTES]))
        frames = list(opener.feed(raw[box.SALT_BYTES :]))
        assert frames[0][0] == box.HEAD
        head = json.loads(frames[0][1])
        return head["s"], b"".join(d for k, d in frames if k == box.DATA), opener.ended


def call(door, body, *, method = "POST", path = gate.PATH, pieces = 1):
    size = max(1, -(-len(body) // pieces))
    chunks = [body[i : i + size] for i in range(0, len(body), size)] or [b""]
    queue = [
        {"type": "http.request", "body": c, "more_body": i < len(chunks) - 1}
        for i, c in enumerate(chunks)
    ]
    sent = []

    async def receive():
        if queue:
            return queue.pop(0)
        await asyncio.sleep(0.05)
        return {"type": "http.disconnect"}

    async def send(message):
        sent.append(message)

    scope = {"type": "http", "method": method, "path": path, "headers": [], "query_string": b""}
    asyncio.run(door(scope, receive, send))
    return sent[0]["status"], b"".join(m.get("body", b"") for m in sent[1:])


async def _echo(scope, receive, send):
    """Stands in for the app: says what reached it."""
    body = b""
    while (message := await receive())["type"] == "http.request":
        body += message["body"]
        if not message["more_body"]:
            break
    told = {
        "path": scope["path"], "query": scope["query_string"].decode(), "method": scope["method"],
        "device": scope["state"][gate.DEVICE_STATE]["id"], "body": base64.b64encode(body).decode(),
        "headers": {k.decode(): v.decode() for k, v in scope["headers"]},
    }
    await send(
        {"type": "http.response.start", "status": 201,
         "headers": [(b"content-type", b"application/json"), (b"set-cookie", b"a=b")]}
    )
    await send({"type": "http.response.body", "body": json.dumps(told).encode()})


@pytest.fixture
def linked(monkeypatch):
    monkeypatch.setattr("auth.authentication.create_access_token", lambda *_a, **_k: "token")
    monkeypatch.setattr(gate, "_WRONG_PAUSE_SECONDS", 0)

    def make(level = "full"):
        key = box.new_key()
        device = devices.add(
            subject = "unsloth", name = "Pixel", model = "p", platform = "Android", level = level,
            key = key,
        )
        return Phone(bytes.fromhex(device["id"]), key), device

    return make


# --- The seal ----------------------------------------------------------------------------------


def test_frames_come_back_in_order_however_they_are_cut():
    key = box.new_key()
    sealer = box.Sealer(key)
    words = bytes(range(256)) * 1000
    raw = sealer.frame(box.HEAD, b"{}") + sealer.data(words, pack = True) + sealer.frame(box.END)
    assert len(raw) < len(words) // 3
    opener = box.Opener(key)
    frames = [f for i in range(0, len(raw), 777) for f in opener.feed(raw[i : i + 777])]
    assert frames[0] == (box.HEAD, b"{}") and frames[-1] == (box.END, b"")
    assert b"".join(d for k, d in frames if k == box.DATA) == words
    assert opener.ended


@pytest.mark.parametrize("change", ["flip", "swap", "drop", "after"])
def test_a_changed_message_does_not_open(change):
    key = box.new_key()
    sealer = box.Sealer(key)
    frames = [sealer.frame(box.HEAD, b"a"), sealer.frame(box.DATA, b"b"), sealer.frame(box.END)]
    if change == "flip":
        frames[1] = frames[1][:-1] + bytes((frames[1][-1] ^ 1,))
    elif change == "swap":
        frames[0], frames[1] = frames[1], frames[0]
    elif change == "drop":
        del frames[1]
    else:
        frames.append(b"\0")
    with pytest.raises(box.BoxError):
        list(box.Opener(key).feed(b"".join(frames)))


def test_a_packed_frame_cannot_grow_without_end():
    import zlib

    packer = zlib.compressobj(9, zlib.DEFLATED, -15)
    bomb = packer.compress(b"\0" * (box.FRAME_BYTES + 1)) + packer.flush()
    key = box.new_key()
    with pytest.raises(box.BoxError):
        list(box.Opener(key).feed(box.Sealer(key).frame(box.PACKED, bomb)))


def test_known_bytes_for_the_phone_app():
    """The same numbers are checked by the Android app's own tests (BoxTest.kt)."""
    key, ask, answer = bytes(range(32)), bytes(range(16)), bytes(range(16, 32))
    assert box.ask_key(key, ask).hex() == ASK_KEY
    assert box.answer_key(key, ask, answer).hex() == ANSWER_KEY
    assert box.Sealer(box.ask_key(key, ask)).frame(box.HEAD, b"hello").hex() == HELLO
    pairing_id, pairing_key = pairing.keys_for("2345678923456789")
    assert (pairing_id.hex(), pairing_key.hex()) == PAIRING


# --- The door ----------------------------------------------------------------------------------


def test_a_linked_device_reaches_the_app_as_the_owner(linked):
    phone, device = linked()
    salt, body = phone.ask(
        "PUT", "/api/linked/me?x=%20y", b"hi" * 50_000,
        {"content-type": "text/x", "authorization": "Bearer mine", "cookie": "c"},
    )
    status, raw = call(gate.DeviceGate(_echo), body, pieces = 9)
    code, data, ended = phone.read(salt, raw)
    told = json.loads(data)
    assert (status, code, ended) == (200, 201, True)
    assert told["path"] == "/api/linked/me" and told["query"] == "x=%20y"
    assert told["device"] == device["id"]
    assert base64.b64decode(told["body"]) == b"hi" * 50_000
    # Its own Authorization and cookies never reach the app.
    assert told["headers"] == {"host": "127.0.0.1", "authorization": "Bearer token", "content-type": "text/x"}


def test_everyone_else_gets_the_same_empty_answer(linked):
    phone, device = linked()
    door = gate.DeviceGate(_echo)
    stranger = Phone(phone.id, box.new_key())
    unknown = Phone(b"\1" * 8, phone.key)
    bodies = [stranger.ask("GET", "/api/linked/me")[1], unknown.ask("GET", "/api/linked/me")[1],
              b"", b"BLP1", b"x" * 500]
    answers = {call(door, body) for body in bodies}
    answers.add(call(door, phone.ask("GET", "/api/linked/me")[1], method = "GET"))
    answers.add(call(door, phone.ask("GET", "/api/linked/me")[1], path = "/"))
    assert answers == {(404, b"")}
    devices.remove(device["id"])
    assert call(door, phone.ask("GET", "/api/linked/me")[1]) == (404, b"")


async def _open_line(door, phone, path = "/api/linked/live"):
    """A phone that listens: what it was sent so far, and the task that ends when the line does."""
    salt, body = phone.ask("GET", path)
    asked, sent, heard = [{"type": "http.request", "body": body, "more_body": False}], [], asyncio.Event()

    async def receive():
        if asked:
            return asked.pop()
        await asyncio.Event().wait()

    async def send(message):
        sent.append(message)
        if len(sent) >= 3:
            heard.set()

    scope = {"type": "http", "method": "POST", "path": gate.PATH, "headers": [], "query_string": b""}
    task = asyncio.create_task(door(scope, receive, send))
    await asyncio.wait_for(heard.wait(), 5)
    return salt, sent, task


async def _talks_on(_scope, receive, send):
    """Stands in for a live line: it never ends by itself."""
    await receive()
    await send({"type": "http.response.start", "status": 200, "headers": [(b"content-type", b"application/x-ndjson")]})
    while True:
        await send({"type": "http.response.body", "body": b"{}\n", "more_body": True})
        await asyncio.sleep(0.01)


def _was_cut(phone, salt, sent):
    # The connection ends properly, but without the seal's own last frame: the phone knows it was not the end.
    assert sent[-1] == {"type": "http.response.body", "body": b"", "more_body": False}
    status, _body, ended = phone.read(salt, b"".join(m.get("body", b"") for m in sent[1:]))
    return status == 200 and not ended


def test_a_removed_phone_hears_nothing_more_on_an_open_line(linked, monkeypatch):
    phone, device = linked()
    other, _other = linked()
    door = gate.DeviceGate(_talks_on)
    monkeypatch.setattr(linked_routes.private, "end_all", lambda _device: None)

    async def go():
        salt, sent, line = await _open_line(door, phone)
        away = await _open_line(door.via("away"), phone, "/api/linked/threads/t/live")
        _salt, _sent, kept = await _open_line(door, other)
        await linked_routes.remove_device(device["id"], owner = "unsloth")
        await asyncio.wait_for(asyncio.gather(line, away[2]), 2)
        assert _was_cut(phone, salt, sent) and _was_cut(phone, away[0], away[1])
        assert not kept.done()
        kept.cancel()
        await asyncio.gather(kept, return_exceptions = True)

    asyncio.run(go())
    assert call(door, phone.ask("GET", "/api/linked/live")[1]) == (404, b"")
    assert not gate._lines


def test_switching_the_line_off_ends_what_is_open(linked, monkeypatch):
    phone, _device = linked()
    door, away = gate.DeviceGate(_talks_on), gate.DeviceGate(_talks_on).via("away")
    server = SimpleNamespace(should_exit = False)
    monkeypatch.setitem(link._servers, "wifi", (server, None, (), door))

    async def go():
        salt, sent, line = await _open_line(door, phone)
        _salt, _sent, kept = await _open_line(away, phone)
        await asyncio.to_thread(link._stop_server, "wifi")
        await asyncio.wait_for(line, 2)
        assert server.should_exit and _was_cut(phone, salt, sent) and not kept.done()
        kept.cancel()
        await asyncio.gather(kept, return_exceptions = True)

    asyncio.run(go())


def test_another_level_only_makes_the_live_lines_start_over(linked):
    phone, device = linked()
    door = gate.DeviceGate(_talks_on)

    async def go():
        salt, sent, line = await _open_line(door, phone)
        _salt, _sent, working = await _open_line(door, phone, "/api/linked/models")
        await asyncio.to_thread(linked_routes.change_device, device["id"], linked_routes.DeviceChange(level = "watch"), "unsloth")
        await asyncio.wait_for(line, 2)
        assert _was_cut(phone, salt, sent) and not working.done()
        await asyncio.to_thread(linked_routes.change_device, device["id"], linked_routes.DeviceChange(name = "Mine"), "unsloth")
        await asyncio.sleep(0.05)
        assert not working.done()
        working.cancel()
        await asyncio.gather(working, return_exceptions = True)

    asyncio.run(go())


def test_a_phone_that_unlinks_itself_is_answered(linked, monkeypatch):
    phone, device = linked()
    monkeypatch.setattr(linked_routes.private, "end_all", lambda _device: None)

    async def app(scope, receive, send):
        if scope["path"].endswith("/live"):
            return await _talks_on(scope, receive, send)
        given = await linked_routes.unlink_me(linked_routes.Request(scope), device)
        await given(scope, receive, send)

    door = gate.DeviceGate(app)

    async def go():
        _salt, _sent, line = await _open_line(door, phone)
        salt, body = phone.ask("DELETE", "/api/linked/me")
        asked, sent = [{"type": "http.request", "body": body, "more_body": False}], []

        async def receive():
            return asked.pop() if asked else {"type": "http.disconnect"}

        async def send(message):
            sent.append(message)

        await door({"type": "http", "method": "POST", "path": gate.PATH, "headers": [], "query_string": b""}, receive, send)
        await asyncio.wait_for(line, 2)
        return phone.read(salt, b"".join(m.get("body", b"") for m in sent[1:]))

    status, _body, ended = asyncio.run(go())
    assert (status, ended) == (204, True)


def test_a_recorded_request_does_not_work_twice(linked):
    phone, _device = linked()
    door = gate.DeviceGate(_echo)
    _salt, body = phone.ask("GET", "/api/linked/me")
    assert call(door, body)[0] == 200
    assert call(door, body) == (404, b"")
    assert call(door.via("away"), body) == (404, b"")


def test_a_wrong_clock_is_told_the_time(linked):
    phone, _device = linked()
    phone.skew = -3_600_000
    salt, body = phone.ask("GET", "/api/linked/me")
    code, data, _ended = phone.read(salt, call(gate.DeviceGate(_echo), body)[1])
    assert code == 425
    assert abs(json.loads(data)["now"] - time.time() * 1000) < 5_000


@pytest.mark.parametrize(
    ("level", "method", "path", "allowed"),
    [
        ("watch", "GET", "/api/linked/home", True),
        ("watch", "GET", "/api/linked/machine", True),
        ("watch", "POST", "/api/linked/turn", False),
        ("watch", "POST", "/api/linked/approve", False),
        ("chat", "POST", "/api/linked/approve", True),
        ("watch", "POST", "/api/linked/speak", False),
        ("chat", "POST", "/api/linked/speak", True),
        ("chat", "GET", "/api/linked/voices", True),
        ("chat", "POST", "/api/linked/load", False),
        ("full", "POST", "/api/linked/load", True),
        ("full", "POST", "/api/chat/projects/p1/git/push", True),
        ("watch", "GET", "/api/chat/projects/p1/git/pull-request", True),
        ("chat", "POST", "/api/chat/projects/p1/git/pull-request", False),
        ("full", "POST", "/api/chat/projects/p1/git/pull-request", True),
        ("full", "POST", "/api/chat/projects/p1/git/pull-request/merge", True),
        ("chat", "POST", "/api/chat/projects/p1/git/push", False),
        ("chat", "PUT", "/api/chat/projects/p1/git/identity", False),
        ("full", "PUT", "/api/chat/projects/p1/git/identity", True),
        ("chat", "POST", "/api/linked/words", False),
        ("full", "POST", "/api/linked/words", True),
        ("full", "POST", "/api/chat/projects/p1/git/worktrees", False),
        ("watch", "GET", "/api/inference/sandbox/t1", True),
        ("watch", "GET", "/api/inference/sandbox/t1/out/sales%20report.xlsx", True),
        ("full", "POST", "/api/inference/sandbox/t1/open", False),
        ("full", "GET", "/api/inference/sandbox/t1/out/.env", False),
        ("full", "GET", "/api/inference/sandbox/t1/%2Eenv", False),
    ],
)
def test_levels(linked, level, method, path, allowed):
    phone, _device = linked(level)
    salt, body = phone.ask(method, path)
    code, _data, _ended = phone.read(salt, call(gate.DeviceGate(_echo), body)[1])
    assert code == (201 if allowed else 403)


@pytest.mark.parametrize(
    ("method", "path"),
    [
        ("PUT", "/api/chat/projects/p1/working-folder"),
        ("DELETE", "/api/chat/projects/p1/working-folder"),
        ("PATCH", "/api/chat/threads/t1"),
        ("PUT", "/api/chat/settings"),
        ("POST", "/api/inference/tool-confirm"),
        ("POST", "/api/inference/tool-permission"),
        ("POST", "/api/inference/chat-runs"),
        ("POST", "/v1/chat/completions"),
        ("GET", "/api/linked-devices"),
        ("POST", "/api/linked-devices/code"),
        ("GET", "/api/auth/api-keys"),
        ("POST", "/api/auth/change-password"),
        ("GET", "/api/providers/"),
        ("POST", "/api/github/token"),
        ("POST", "/api/voice/setup"),
        ("DELETE", "/api/voice"),
        ("PUT", "/api/settings/trusted-tool-folders"),
        ("GET", "/api/chat/export"),
        ("GET", "/api/linked/threads/%2e%2e%2f%2e%2e%2fauth"),
        ("GET", "/api/linked/threads/../../auth/api-keys"),
        ("GET", "/api/inference/sandbox/t1/../../auth/api-keys"),
        ("GET", "//api/linked/me"),
        ("GET", "/api/linked/me/"),
        ("get", "/api/linked/me"),
    ],
)
def test_no_level_may_touch_the_lock_the_keys_or_the_settings(method, path):
    assert access.needed_level(method, path) is None
    assert not any(access.may(level, method, path) for level in access.LEVELS)


# --- Linking -----------------------------------------------------------------------------------


def _use_code(door, code, nonce = b"n" * 16, path = "/link"):
    pairing_id, key = pairing.keys_for(pairing.clean_code(code))
    phone = Phone(pairing_id, key)
    salt, body = phone.ask(
        "POST", path, json.dumps({"nonce": nonce.hex(), "name": "Ada's phone", "model": "Pixel 9"}).encode()
    )
    status, raw = call(door, body)
    return phone.read(salt, raw) if status == 200 else (status, raw, None)


def test_a_code_links_one_phone_once(linked, monkeypatch):
    monkeypatch.setattr(link, "computer_name", lambda: "Desk")
    came = []
    door = gate.DeviceGate(_echo, came.append)
    made = pairing.begin("chat", "unsloth")
    code, data, _ = _use_code(door, pairing.shown_code(made.code).lower())
    given = json.loads(data)
    assert code == 200 and given["level"] == "chat" and given["computer"] == "Desk"
    # The reply was lost: the same phone asks again and gets the same key, not a second device.
    assert json.loads(_use_code(door, made.code)[1])["key"] == given["key"]
    assert _use_code(door, made.code, nonce = b"m" * 16)[0] == 410
    assert [d["name"] for d in came] == ["Ada's phone"] == [d["name"] for d in devices.list_all()]
    key = base64.urlsafe_b64decode(given["key"] + "=")
    phone = Phone(bytes.fromhex(given["id"]), key)
    salt, body = phone.ask("GET", "/api/linked/me")
    assert phone.read(salt, call(door, body)[1])[0] == 201


def test_a_code_does_nothing_else_and_runs_out(linked, monkeypatch):
    door = gate.DeviceGate(_echo)
    made = pairing.begin("full", "unsloth")
    assert _use_code(door, made.code, path = "/api/linked/home")[0] == 403
    made.expires_at = time.monotonic() - 1
    assert _use_code(door, made.code)[0] == 404
    first = pairing.begin("full", "unsloth")
    pairing.begin("full", "unsloth")
    assert _use_code(door, first.code)[0] == 404


def test_the_key_is_not_stored_as_it_is(linked):
    import sqlite3

    from utils.paths import studio_db_path

    phone, device = linked()
    assert devices.key_of(device["id"]) == phone.key
    conn = sqlite3.connect(studio_db_path())
    everything = "\n".join(conn.iterdump())
    conn.close()
    assert device["id"] in everything
    assert phone.key.hex() not in everything.lower()
    assert base64.b64encode(phone.key).decode() not in everything


# --- What the phone is shown -------------------------------------------------------------------


def _chunk(seq, **payload):
    return {"seq": seq, "type": "chunk", "payload": payload, "createdAt": 1000 + seq * 10}


def _delta(seq, end = None, **delta):
    return _chunk(seq, choices = [{"index": 0, "delta": delta, "finish_reason": end}])


def test_a_run_folds_into_steps_and_grows_by_small_changes():
    fold = folding.RunFold()
    message = {"id": "a1", "threadId": "t", "role": "assistant", "createdAt": 5}
    views, ops = [], []
    events = [
        _delta(1, reasoning_content = "Look at "),
        _delta(2, reasoning_content = "it."),
        _delta(3, content = "I'll run it."),
        _chunk(4, type = "tool_start", tool_name = "terminal", tool_call_id = "c0",
               arguments = {"command": "npm test"}, approval_id = "ap1", awaiting_confirmation = True),
        _chunk(5, type = "tool_approved", tool_call_id = "c0", approval_id = "ap1"),
        _chunk(6, type = "tool_output", tool_call_id = "c0", text = "ok 1\n"),
        _chunk(7, type = "tool_end", tool_call_id = "c0", result = "Exit code 1:\nok 1\n"),
        _delta(8, content = "One "),
        _delta(9, content = "failed."),
    ]
    before = view.message_view({**message, "content": []}, fold = fold, running = True)
    for event in events:
        fold.feed(event)
        after = view.message_view({**message, "content": fold.content()}, fold = fold, running = True)
        ops.append([op["op"] for op in view.changes(before, after)])
        views.append(after)
        before = after
    assert [p["t"] for p in views[-1]["parts"]] == ["think", "text", "tool", "text"]
    asking, allowed, output, done = (views[i]["parts"][2] for i in (3, 4, 5, 6))
    assert (asking["state"], asking["ask"]) == ("ask", "ap1")
    assert allowed["state"] == "run" and "ask" not in allowed
    assert output["out"] == "ok 1\n" and output["live"]
    assert done["state"] == "failed" and "live" not in done
    assert ops[1] == ["add"] and ops[8] == ["add"]


def test_long_results_keep_their_end_and_pictures_become_links():
    data = "data:image/png;base64," + base64.b64encode(b"picture").decode()
    message = {
        "id": "u1", "threadId": "t1", "role": "user", "createdAt": 1, "content": [],
        "attachments": [{"type": "image", "name": "a.png", "content": [{"type": "image", "image": data}]}],
    }
    [part] = view.message_view(message)["parts"]
    assert part["src"].startswith("/api/linked/threads/t1/messages/u1/pictures/")
    assert view.find_picture(message, part["src"].rsplit("/", 1)[1]) == data
    assert access.may("watch", "GET", part["src"])
    step = {"type": "tool-call", "toolCallId": "c", "toolName": "terminal", "args": {},
            "result": "start" + "x" * 50_000 + "the error"}
    [shown] = view.message_view({**message, "role": "assistant", "attachments": None, "content": [step]})["parts"]
    assert shown["cut"] and shown["out"].startswith("start") and shown["out"].endswith("the error")
    assert len(shown["out"]) < 7_000


def _png(wide, tall) -> str:
    from io import BytesIO

    from PIL import Image

    out = BytesIO()
    Image.effect_noise((wide, tall), 90).convert("RGB").save(out, "PNG")
    return base64.b64encode(out.getvalue()).decode()


def test_pictures_the_model_looked_at_are_links_and_no_text():
    one, two = _png(900, 600), _png(40, 40)
    fold = folding.RunFold()
    # A small model gives two steps of one answer the same id.
    for seq, (path, data) in enumerate((("shots/a.png", one), ("C:\\x\\b.png", two))):
        fold.feed(_chunk(seq * 2 + 1, type = "tool_start", tool_name = "view_image", tool_call_id = "call_0",
                         arguments = {"path": path}))
        envelope = json.dumps([{"data": data, "mimeType": "image/png"}])
        fold.feed(_chunk(seq * 2 + 2, type = "tool_end", tool_call_id = "call_0",
                         result = f"Opened image.\n__MCP_IMAGES__:{envelope}"))
    message = {"id": "a1", "threadId": "t1", "role": "assistant", "createdAt": 1, "content": fold.content()}
    steps = view.message_view(message)["parts"]
    assert [s["out"] for s in steps] == ["Opened image."] * 2
    assert [p["title"] for s in steps for p in s["pictures"]] == ["a.png", "b.png"]
    links = [p["src"] for s in steps for p in s["pictures"]]
    assert all(access.may("watch", "GET", link) for link in links)
    assert [view.find_picture(message, link.rsplit("/", 1)[1]) for link in links] == [
        f"data:image/png;base64,{data}" for data in (one, two)
    ]
    # The model still sees them when the chat goes on, and one that can't see gets no data to read.
    asked = {"id": "u1", "threadId": "t1", "role": "user", "createdAt": 0, "content": [{"type": "text", "text": "Look"}]}
    saved = [asked, {**message, "parentId": "u1"}]
    for sees in (True, False):
        sent, _ = turns.messages_for_model(
            {"id": "t1"}, None, saved, "a1", sees_pictures = sees, keep_thinking = False
        )
        got = [m["content"] for m in sent if m["role"] == "tool"]
        assert [data in content for data, content in zip((one, two), got)] == [sees, sees]
        assert all(content.startswith("Opened image.") for content in got)


def test_a_picture_can_be_opened_while_the_answer_goes_on(monkeypatch):
    big = _png(900, 600)
    part = {"type": "tool-call", "toolCallId": "c", "toolName": "view_image", "args": {},
            "result": {"text": "Opened image.", "images": [{"data": big, "mimeType": "image/png"}]}}
    saved = {"id": "a1", "threadId": "t1", "role": "assistant", "createdAt": 1, "content": []}
    grown = {**saved, "content": [part]}
    monkeypatch.setattr(linked_routes, "_message", lambda *_: saved)
    monkeypatch.setattr(folding, "with_folded", lambda messages: [grown])
    [step] = view.message_view(grown)["parts"]
    name = step["pictures"][0]["src"].rsplit("/", 1)[1]
    whole = linked_routes.picture("t1", "a1", name, None, {"id": "d1"})
    small = linked_routes.picture("t1", "a1", name, 480, {"id": "d1"})
    assert (whole.body, whole.media_type) == (base64.b64decode(big), "image/png")
    assert small.media_type == "image/webp" and len(small.body) < len(whole.body)
    # Kept under the same name on the phone otherwise.
    assert small.headers["etag"] != whole.headers["etag"]
    with pytest.raises(linked_routes.HTTPException):
        linked_routes.picture("t1", "a1", "0" * 24, None, {"id": "d1"})


def test_a_row_of_pictures_travels_small():
    from io import BytesIO

    from PIL import Image

    raw = base64.b64decode(_png(900, 600))
    small = view.small_picture(raw, 480)
    assert len(small) < len(raw) / 4
    assert Image.open(BytesIO(small)).size == (480, 320)
    assert view.small_picture(base64.b64decode(_png(40, 40)), 480) is None
    assert view.small_picture(b"no picture", 480) is None


def test_thinking_written_into_the_text_is_split_out():
    parts = folding.split_thinking([{"type": "text", "text": "<think>hm</think>Yes. <think>more"}])
    assert [(p["type"], p["text"]) for p in parts] == [
        ("reasoning", "hm"), ("text", "Yes. "), ("reasoning", "more")
    ]


# --- A turn ------------------------------------------------------------------------------------


def _turn(**fields):
    return turns.Turn(**{"messageId": "m" * 12, "runId": "r" * 12, "text": "Hello", **fields})


def test_a_phone_cannot_ask_for_full_access():
    for fields in ({"mode": "full"}, {"mode": "off"}, {"sandbox_level": "low"}, {"bypass": True}):
        with pytest.raises(ValueError):
            _turn(**fields)


def test_tools_keep_the_folder_lock():
    project = {"id": "p1", "side": "code", "workingFolder": "C:/x"}
    fields = turns.tool_fields(
        _turn(), {"id": "t1"}, project, {}, supports_tools = True, full_access = False
    )
    assert fields["sandbox_level"] == "high" and fields["permission_mode"] == "auto"
    assert "bypass_permissions" not in fields and "confirm_tool_calls" not in fields
    assert {"terminal", "edit_file"} <= set(fields["enabled_tools"])
    ask = turns.tool_fields(
        _turn(mode = "ask"), {"id": "t1"}, project, {}, supports_tools = True, full_access = False
    )
    assert ask["confirm_tool_calls"] is True


def test_a_chat_from_the_phone_makes_files_and_has_no_terminal():
    def fields(project = None, settings = None, **turn):
        return turns.tool_fields(
            _turn(**turn), {"id": "t1"}, project, settings or {}, supports_tools = True, full_access = False
        )

    # A folder picked in Chat is one to read and write in, not a coding project.
    folder = {"id": "p1", "side": "chat", "workingFolder": "C:/x"}
    for project in (None, folder):
        given = fields(project)["enabled_tools"]
        assert {"python", "edit_file", "view_image"} <= set(given)
        assert not {"terminal", "update_todos", "github"} & set(given)
    assert fields(settings = {"codeToolsEnabled": False})["enable_tools"] is False
    # "Plan only", kept from Code as the usual level, would refuse every file.
    assert fields(settings = {"permissionMode": "plan"})["permission_mode"] == "auto"
    assert fields({**folder, "side": "code"}, {"permissionMode": "plan"})["permission_mode"] == "plan"
    # "Ask first" counts where there is something of one's own to be asked about.
    asked = {"permissionMode": "ask"}
    assert fields(settings = asked)["permission_mode"] == "auto"
    assert fields(folder, asked)["permission_mode"] == "ask"
    assert fields(settings = {**asked, "mcpEnabledForChat": True})["permission_mode"] == "ask"
    assert fields(mode = "ask")["permission_mode"] == "auto"
    assert "python" not in fields(files = False).get("enabled_tools", [])
    assert "python" in fields(settings = {"codeToolsEnabled": False}, files = True)["enabled_tools"]
    assert "python" in fields({**folder, "side": "code"}, files = False)["enabled_tools"]


def test_a_coding_job_from_the_phone_runs_until_it_is_done():
    folder = {"id": "p1", "side": "code", "workingFolder": "C:/x"}

    def limit(project, settings):
        return turns.tool_fields(
            _turn(), {"id": "t1"}, project, settings, supports_tools = True, full_access = False
        )["max_tool_calls_per_message"]

    # It was 25 for everything, whatever the window did.
    assert limit(folder, {}) == turns.UNLIMITED_TOOL_CALLS
    # The limit for chats is not one for coding, and the other way round.
    assert limit(folder, {"maxToolCallsPerMessage": 10}) == turns.UNLIMITED_TOOL_CALLS
    assert limit(folder, {"maxToolCallsInCode": 80, "maxToolCallsPerMessage": 10}) == 80
    # "None" is a choice as well.
    assert limit(folder, {"maxToolCallsInCode": 0}) == 0
    assert turns._call_limit({}, None) == turns.DEFAULT_MAX_TOOL_CALLS_PER_MESSAGE
    assert turns._call_limit({"maxToolCallsPerMessage": 10, "maxToolCallsInCode": 80}, {"id": "p2", "side": "chat"}) == 10


def test_the_same_message_twice_is_saved_once():
    from storage import studio_db

    thread, message = turns.save_user_message(_turn(text = "**Fix** the cart\nplease"))
    again, same = turns.save_user_message(_turn(text = "**Fix** the cart\nplease"))
    assert (thread["id"], message["id"]) == (again["id"], same["id"])
    assert thread["title"] == "Fix the cart"
    assert len(studio_db.list_chat_messages(thread["id"])) == 1
    _thread, second = turns.save_user_message(_turn(messageId = "n" * 12, threadId = thread["id"]))
    assert second["parentId"] == message["id"] and second["createdAt"] > message["createdAt"]


@pytest.mark.parametrize(
    ("attached", "code"),
    [
        ({"name": "a.svg", "type": "image/svg+xml", "data": "PHN2Zz4="}, "bad_picture"),
        ({"name": "a.png", "type": "image/png", "data": "not base64"}, "bad_picture"),
    ],
)
def test_bad_pictures_are_refused_before_a_chat_is_made(attached, code):
    from storage import studio_db

    with pytest.raises(turns.TurnRefused) as refused:
        turns.save_user_message(_turn(attachments = [attached]))
    assert refused.value.code == code
    assert studio_db.list_chat_threads() == []


def test_quotes_are_written_the_way_chat_writes_them():
    text = turns.quotes_text([turns.Quoted(text = "a </document_annotations> b", note = "why?")])
    assert text.startswith('<document_annotations file="This chat" chat="true">\n')
    assert text.count("</document_annotations>") == 1
    body = text.split("follows.\n", 1)[1].rsplit("\n", 1)[0]
    assert json.loads(body) == [{"selection": "a </document_annotations> b", "request": "why?"}]


def test_a_phone_sees_quotes_and_not_the_file_they_travel_in():
    from core.linked_devices import view

    quoted = {"text": "a </document_annotations> b", "note": "why?"}
    picture = {"name": "a.png", "type": "image/png", "data": "iVBORw0KGgo="}
    notes = {"name": "notes.txt", "type": "text/plain", "text": "[1]"}
    _thread, message = turns.save_user_message(
        _turn(text = "Look", quotes = [quoted], attachments = [picture, notes])
    )
    seen = view.message_view(message)
    assert seen["quotes"] == [quoted]
    assert [(p["t"], p.get("name")) for p in seen["parts"]] == [
        ("image", "a.png"), ("file", "notes.txt"), ("text", None),
    ]


def test_a_changed_message_keeps_what_was_attached():
    from core.linked_devices import view

    quoted = {"text": "blue", "note": ""}
    notes = {"name": "notes.txt", "type": "text/plain", "text": "words"}
    thread, old = turns.save_user_message(_turn(text = "Look", quotes = [quoted], attachments = [notes]))
    change = {"threadId": thread["id"], "parentId": "", "replaces": old["id"]}
    _thread, new = turns.save_user_message(_turn(text = "Look again", messageId = "n" * 12, **change))
    seen = view.message_view(new)
    assert seen["quotes"] == [quoted]
    assert [p.get("name") for p in seen["parts"]] == ["notes.txt", None]
    assert new["parentId"] is None
    assert {a["id"] for a in new["attachments"]}.isdisjoint(a["id"] for a in old["attachments"])


# --- Answering a step --------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("level", "outside", "decision", "code"),
    [
        ("chat", False, "allow", None),
        ("chat", True, "allow", 403),
        ("chat", True, "deny", None),
        ("full", True, "allow", None),
    ],
)
def test_a_step_outside_the_folder_needs_full_control(level, outside, decision, code):
    from fastapi import HTTPException

    from routes.linked_devices import ApproveRequest, approve
    from state import tool_approvals

    approval = tool_approvals.new_approval_id()
    slot = tool_approvals.begin_tool_decision("s", approval)
    slot["host_access"] = outside
    body = ApproveRequest(id = approval, decision = decision)
    try:
        if code is None:
            assert approve(body, {"level": level}) == {"resolved": True}
            assert slot["decision"] == decision
            with pytest.raises(HTTPException) as again:
                approve(body, {"level": level})
            assert again.value.status_code == 409
        else:
            with pytest.raises(HTTPException) as refused:
                approve(body, {"level": level})
            assert refused.value.status_code == code
            assert slot["decision"] is None
    finally:
        tool_approvals.abort_tool_decision(slot, approval)


# --- Messages that wait ------------------------------------------------------------------------


class _Runs:
    """Answers going on, as the store tells them."""

    def __init__(self):
        self.active, self.ended, self.looks = [], {}, 0

    def list_active(self, _thread_id):
        self.looks += 1
        return [{"id": run} for run in self.active]

    def get_run_state(self, run_id):
        return {"status": self.ended[run_id]} if run_id in self.ended else None

    def end(self, status = "completed"):
        self.ended[self.active.pop()] = status


@pytest.fixture
def waiting_chat(monkeypatch, linked):
    _phone, device = linked("chat")
    runs, sent = _Runs(), []
    for name in ("list_active", "get_run_state"):
        monkeypatch.setattr(f"storage.chat_generation_runs_db.{name}", getattr(runs, name))
    monkeypatch.setattr(queue, "_LOOK_SECONDS", 0.01)

    async def start(turn, _request, _subject, *, level, timezone):
        sent.append((turn.text, level, timezone, len(turn.attachments)))
        runs.active.append(turn.runId)

    monkeypatch.setattr(turns, "start_turn", start)

    def add(text, number, **fields):
        turn = _turn(
            text = text, threadId = "t1", messageId = f"message{number}", runId = f"running{number}",
            **fields,
        )
        queue.add(turn, device_id = device["id"], timezone = "Asia/Kolkata")

    return runs, sent, add, device


async def _until(done):
    for _ in range(1000):
        if done():
            return
        await asyncio.sleep(0.01)
    raise AssertionError("it never happened")


def _texts():
    return [(i["text"], i.get("held", False)) for i in queue.waiting("t1")]


def test_what_waits_goes_out_one_by_one(waiting_chat):
    runs, sent, add, _device = waiting_chat
    runs.active.append("first")
    add("One", 1)
    add("Two", 2)
    add("Two", 2)
    assert _texts() == [("One", False), ("Two", False)] and queue.counts() == {"t1": 2}

    async def go():
        queue.pump("t1", None, "unsloth")
        await asyncio.sleep(0.05)
        assert sent == []
        runs.end()
        await _until(lambda: len(sent) == 1)
        await asyncio.sleep(0.05)
        assert len(sent) == 1
        runs.end()
        await _until(lambda: len(sent) == 2)
        await _until(lambda: not queue.waiting("t1"))

    asyncio.run(go())
    assert sent == [("One", "chat", "Asia/Kolkata", 0), ("Two", "chat", "Asia/Kolkata", 0)]


@pytest.mark.parametrize("ending", ["cancelled", "failed"])
def test_after_a_stop_the_rest_waits_for_a_word(waiting_chat, ending):
    runs, sent, add, _device = waiting_chat
    runs.active.append("first")
    for number, text in enumerate(("One", "Two", "Three"), 1):
        add(text, number)

    async def go():
        queue.pump("t1", None, "unsloth")
        await _until(lambda: runs.looks > 1)
        runs.end(ending)
        await _until(lambda: all(held for _text, held in _texts()))
        assert sent == []
        # Two at once become one message, and what was left goes on after it.
        assert queue.send_now("t1", ["message2", "message3"])
        assert _texts() == [("Two\n\nThree", False), ("One", False)]
        queue.pump("t1", None, "unsloth")
        await _until(lambda: len(sent) == 1)
        runs.end()
        await _until(lambda: len(sent) == 2)

    asyncio.run(go())
    assert [text for text, *_ in sent] == ["Two\n\nThree", "One"]


def test_send_now_goes_after_the_stop_it_caused(waiting_chat):
    runs, sent, add, _device = waiting_chat
    runs.active.append("first")
    add("One", 1)

    async def go():
        queue.pump("t1", None, "unsloth")
        await _until(lambda: runs.looks > 1)
        queue.send_now("t1", None)
        runs.end("cancelled")
        await _until(lambda: len(sent) == 1 and not queue.waiting("t1"))

    asyncio.run(go())
    assert not queue.send_now("t1", None)


def test_send_now_while_the_queue_is_being_read(waiting_chat, monkeypatch):
    runs, sent, add, _device = waiting_chat
    runs.active.append("first")
    add("One", 1)
    read, raced = queue._rows, []

    def rows(thread_id):
        found = read(thread_id)
        if runs.looks > 2 and not raced:
            raced.append(True)
            queue.send_now("t1", None)
            runs.end("cancelled")
        return found

    async def go():
        monkeypatch.setattr(queue, "_rows", rows)
        queue.pump("t1", None, "unsloth")
        await _until(lambda: len(sent) == 1 and not queue.waiting("t1"))

    asyncio.run(go())


def test_a_phone_that_was_turned_down_sends_nothing_more(waiting_chat):
    runs, sent, add, device = waiting_chat
    add("One", 1)
    devices.update(device["id"], level = "watch")

    async def go():
        queue.pump("t1", None, "unsloth")
        await _until(lambda: not queue.waiting("t1"))

    asyncio.run(go())
    assert sent == []


def test_a_waiting_message_can_be_taken_back(waiting_chat):
    _runs, _sent, add, _device = waiting_chat
    add("One", 1, attachments = [{"name": "a.txt", "type": "text/plain", "text": "hi"}])
    assert queue.waiting("t1")[0]["files"] == 1
    body = queue.take("t1", "message1")
    assert body["text"] == "One" and body["attachments"][0]["text"] == "hi"
    assert queue.take("t1", "message1") is None and queue.waiting("t1") == []


def test_a_restart_holds_what_waits(waiting_chat):
    _runs, _sent, add, _device = waiting_chat
    add("One", 1)
    queue._ready.clear()
    assert _texts() == [("One", True)]


def test_a_refused_message_stays_and_says_why(waiting_chat, monkeypatch):
    _runs, _sent, add, _device = waiting_chat
    add("One", 1)

    async def refuse(*_a, **_k):
        raise turns.TurnRefused("no_model", "No model is loaded on the computer.")

    monkeypatch.setattr(turns, "start_turn", refuse)

    async def go():
        queue.pump("t1", None, "unsloth")
        await _until(lambda: queue.waiting("t1")[0].get("held"))

    asyncio.run(go())
    assert queue.waiting("t1")[0]["problem"] == "No model is loaded on the computer."


def test_the_effort_bar_shows_only_levels_the_model_has(monkeypatch):
    from core.linked_devices import efforts
    from routes import providers

    toggle = {"supports_reasoning": True, "reasoning_style": "enable_thinking"}
    levels = {**toggle, "reasoning_style": "enable_thinking_effort", "reasoning_effort_levels": ["max", "low", "high"]}
    always = {**levels, "reasoning_always_on": True}
    by_effort = {"reasoning": True, "reasoning_style": "reasoning_effort"}
    assert efforts.stops(None) == efforts.stops({"supports_reasoning": False}) == []
    assert efforts.stops(toggle) == ["off", "high"]
    assert efforts.stops({**toggle, "reasoning_always_on": True}) == []
    assert efforts.stops(levels) == ["off", "low", "high", "max"]
    assert efforts.stops(always) == ["low", "high", "max"]
    assert efforts.stops(by_effort) == ["low", "medium", "high"]
    assert efforts.stops({**by_effort, "reasoning_effort_levels": ["none", "low"]}) == ["off", "low"]

    known = {"big": {"reasoning": True, "efforts": ["low", "high", "xhigh"]}, "small": {"input": ["text"]}}
    monkeypatch.setattr(providers, "_model_catalog_cache", {"providers": {"openai": known}})
    assert efforts.connection_stops("openai", "Big") == ["low", "high", "xhigh"]
    assert efforts.connection_stops("openai", "small") == []
    assert efforts.connection_stops("openai", "never heard of it") == []


@pytest.mark.parametrize(
    "reply, words",
    [
        ("This commit will close tickets from the corner.", "Close tickets from the corner"),
        ("```\nCommit message: **Add an undo**\n\nIt waits five seconds.\n```", "Add an undo\n\nIt waits five seconds."),
        ('"Fix the total"', "Fix the total"),
        ("  \n", ""),
    ],
)
def test_a_suggested_commit_name_is_only_the_name(reply, words):
    assert short.commit_words(reply) == words


def _short_model(monkeypatch, answer, levels = ("off", "high")):
    """The real chat route's own signature, with a made-up answer behind it."""
    from unittest.mock import create_autospec

    from routes import inference

    route = create_autospec(inference.openai_chat_completions, side_effect = answer)
    monkeypatch.setattr(inference, "openai_chat_completions", route)
    monkeypatch.setattr(
        turns, "loaded_model",
        lambda: {
            "id": "local", "efforts": list(levels),
            "thinking": {"supports_reasoning": True, "reasoning_style": "enable_thinking"},
        },
    )
    return route


def test_a_short_text_is_asked_from_the_running_model_without_thinking(monkeypatch):
    async def answer(payload, _request, _subject):
        return {"choices": [{"message": {"content": "This commit will fix the total."}}]}

    route = _short_model(monkeypatch, answer)
    said = asyncio.run(short.ask(None, short.COMMIT, "a diff", 400, object(), "unsloth"))
    payload = route.call_args.args[0]
    assert short.commit_words(said) == "Fix the total"
    assert (payload.model, payload.stream, payload.max_tokens) == ("local", False, 400)
    assert payload.enable_thinking is False
    assert [m.role for m in payload.messages] == ["system", "user"]


def test_a_model_that_always_thinks_gets_room_for_it(monkeypatch):
    async def answer(payload, _request, _subject):
        return {"choices": [{"message": {"content": "<think>hm</think>Fix it"}}]}

    route = _short_model(monkeypatch, answer, levels = ("low", "high"))
    assert asyncio.run(short.ask(None, "s", "w", 400, object(), "unsloth")) == "Fix it"
    assert route.call_args.args[0].max_tokens == 4000


@pytest.mark.parametrize("content", ["", None, "<think>only thoughts</think>"])
def test_no_words_from_the_model_is_said_as_such(monkeypatch, content):
    async def answer(payload, _request, _subject):
        return {"choices": [{"message": {"content": content}}]}

    _short_model(monkeypatch, answer)
    with pytest.raises(turns.TurnRefused) as refused:
        asyncio.run(short.ask(None, "s", "w", 400, object(), "unsloth"))
    assert refused.value.code == "no_answer"


def test_an_error_behind_the_short_text_does_not_reach_the_phone(monkeypatch):
    from fastapi import HTTPException

    async def answer(payload, _request, _subject):
        raise HTTPException(status_code = 502, detail = "https://key@somewhere said no")

    _short_model(monkeypatch, answer)
    with pytest.raises(turns.TurnRefused) as refused:
        asyncio.run(short.ask(None, "s", "w", 400, object(), "unsloth"))
    assert refused.value.message == "The model didn't respond."


@pytest.mark.parametrize(
    "address, near",
    [
        ("http://127.0.0.1:8080/v1", True), ("http://localhost:11434", True), ("http://[::1]:1/v1", True),
        ("http://192.168.1.20:1234/v1", True), ("http://desk.local/v1", True),
        ("https://api.example.com/v1", False), ("https://127.0.0.1.example.com/v1", False),
        ("https://8.8.8.8/v1", False), ("http://0.0.0.0/v1", False), ("not an address", False), (None, False),
    ],
)
def test_whether_a_connection_stays_in_the_house(address, near):
    from core.linked_devices.servers import is_near

    assert is_near(address) is near


def test_thinking_is_not_part_of_a_short_answer():
    reply = {"choices": [{"message": {"content": "<think>\nhm\n</think>\n\nFix the total"}}]}

    class Sent:
        body = json.dumps(reply).encode()

    assert short.text_of(Sent()) == "Fix the total"


@pytest.mark.parametrize("worktree", [False, True])
def test_the_branch_is_read_without_starting_git(tmp_path, worktree):
    from core.linked_devices.overview import branch_of

    folder = tmp_path / "shop"
    folder.mkdir()
    state = folder / ".git"
    if worktree:
        state = tmp_path / "main" / ".git" / "worktrees" / "shop"
        (folder / ".git").write_text(f"gitdir: {state}\n", encoding = "utf-8")
    assert branch_of(str(folder)) is None
    state.mkdir(parents = True)
    (state / "HEAD").write_text("ref: refs/heads/fix/cart\n", encoding = "utf-8")
    assert branch_of(str(folder)) == "fix/cart"
    (state / "HEAD").write_text("0123456789abcdef0123456789abcdef01234567\n", encoding = "utf-8")
    assert branch_of(str(folder)) is None
    assert branch_of(None) is None


def test_a_question_in_the_list_says_when_it_was_shortened(monkeypatch):
    """A phone only allows what it could show whole, so it has to know that there is more."""
    from core.linked_devices import overview, view

    long = {"toolApprovalId": "a1", "toolCallId": "c1", "toolName": "terminal", "args": {"command": "x" * 200_000}}
    args, cut = view._args(long)
    assert cut and len(args["command"]) < 200_000
    args, cut = view._args({**long, "args": {"command": "ls"}})
    assert args == {"command": "ls"} and not cut


def test_how_the_computer_is_doing():
    from core.linked_devices import machine

    now = machine.reading()
    assert 0 < now["memory"]["used"] <= now["memory"]["total"]
    assert now["disk"]["free"] <= now["disk"]["total"]
    # Nothing in it names the person, the folders or what is open.
    assert set(now) == {"memory", "app", "busy", "cards", "disk"}


def test_a_phone_hears_which_model_is_running(monkeypatch):
    """Said once at the start, also when it is none, and then only when it changes."""
    from core.linked_devices import overview
    from storage import studio_db

    running = [None, None, {"id": "a"}, {"id": "a"}, None]
    monkeypatch.setattr(overview, "_loaded_model", lambda: running.pop(0) if len(running) > 1 else running[0])
    monkeypatch.setattr(overview, "_HOME_EVERY_SECONDS", 0)
    monkeypatch.setattr(overview, "active_runs", lambda: [])
    monkeypatch.setattr(overview, "home", lambda watch: {})
    monkeypatch.setattr(overview, "_home_ops", lambda before, after: [])
    monkeypatch.setattr(studio_db, "get_chat_history_revisions", lambda ids: (1, {}))

    async def listen():
        said = []
        lines = overview.follow_home("phone")
        async for text in lines:
            op = json.loads(text)
            if op["op"] == "model":
                said.append(op["model"])
            if len(said) == 3:
                await lines.aclose()
                return said

    assert asyncio.run(asyncio.wait_for(listen(), 10)) == [None, {"id": "a"}, None]


def test_a_cut_off_answer_says_why():
    from core.linked_devices import overview
    from storage import chat_generation_runs_db as runs
    from storage import studio_db

    studio_db.upsert_chat_thread({"id": "t", "title": "T", "modelType": "base", "createdAt": 1, "updatedAt": 1})
    before = None
    for number in range(2):
        asked, reply = f"u{number}", f"a{number}"
        studio_db.upsert_chat_message(
            {"id": asked, "threadId": "t", "parentId": before, "role": "user",
             "content": [{"type": "text", "text": "Hi"}], "createdAt": 10 * number + 1}
        )
        runs.create_run(
            run_id = f"r{number}", owner_subject = "unsloth", thread_id = "t", user_message_id = asked,
            assistant_message_id = reply, request_payload = {"messages": [{"role": "user", "content": "Hi"}]},
        )
        runs.reconcile_runs(error = "The model ran out of memory")
        before = reply
    conn = studio_db.get_connection()
    conn.execute("UPDATE chat_generation_runs SET finish_reason = 'error' WHERE id = 'r1'")
    runs._sync_assistant_status_locked(conn, "r1", "failed")
    # A reply from before the message itself said why.
    conn.execute("UPDATE chat_messages SET metadata_json = json_remove(metadata_json, '$.generationError') WHERE id = 'a0'")
    conn.commit()
    conn.close()
    messages, active = overview.thread_views("t", overview.RunWatch())
    assert active is None
    said = {m["id"]: m["info"]["error"] for m in messages if m.get("failed")}
    assert said == {"a0": runs.CLOSED_WHILE_WRITING, "a1": "The model ran out of memory"}


def test_a_quiet_line_speaks_as_often_as_the_phone_asked(monkeypatch):
    from core.linked_devices import overview
    from routes import linked_devices as routes

    async def follow():
        lines = overview.follow_home("phone", 0.02)
        started, heard = time.monotonic(), 0
        async for text in lines:
            heard += json.loads(text)["op"] == "alive"
            if heard == 3:
                await lines.aclose()
                return time.monotonic() - started

    monkeypatch.setattr(overview, "_HOME_EVERY_SECONDS", 0.01)
    assert asyncio.run(asyncio.wait_for(follow(), 10)) < 5
    limits = {type(rule).__name__: rule for rule in routes._BEAT.metadata}
    assert (routes._BEAT.default, limits["Ge"].ge, limits["Le"].le) == (15, 3, 30)


def test_an_idle_line_is_let_go_by_the_phone_first(monkeypatch):
    """A message sent on a line the computer has just closed would be lost on its way."""
    import pathlib
    import re
    import socket
    import threading

    async def app(scope, receive, send):
        await send({"type": "http.response.start", "status": 404, "headers": [(b"content-length", b"0")]})
        await send({"type": "http.response.body", "body": b""})

    loop = asyncio.new_event_loop()
    threading.Thread(target = loop.run_forever, daemon = True).start()
    door = socket.create_server(("127.0.0.1", 0))
    monkeypatch.setattr(link, "_servers", {})
    try:
        link._serve(app, loop, "test", app, [door])
        server, future, *_ = link._servers["test"]
        kept = server.config.timeout_keep_alive
        server.should_exit = True
        future.result(10)
    finally:
        loop.call_soon_threadsafe(loop.stop)
    phone = pathlib.Path(link.__file__).parents[4] / "android/app/src/main/java/app/taude/line/Line.kt"
    if not phone.exists():
        pytest.skip("the phone app is not part of this copy")
    there = int(re.search(r"ConnectionPool\(\d+, (\d+), TimeUnit\.SECONDS\)", phone.read_text(encoding = "utf-8"))[1])
    assert there + 10 <= kept


def test_routes_called_directly_get_every_value(monkeypatch):
    """FastAPI fills in ``Query`` and ``Header`` defaults only for a real request. A route that calls
    another one's function itself has to pass them, or the other gets the placeholder."""
    import inspect

    from fastapi.params import Param
    from fastapi.responses import JSONResponse
    from routes import inference, linked_devices

    given = {}

    async def hears(request, **values):
        given.update(values)
        return JSONResponse({"text": "hello", "language": None})

    wanted = {
        name for name, value in inspect.signature(inference.transcribe_audio_raw).parameters.items()
        if isinstance(value.default, Param)
    }
    monkeypatch.setattr(inference, "transcribe_audio_raw", hears)

    class Status:
        body = json.dumps({"gguf": {"available": True, "downloaded_models": ["small"]}})

    async def status(**_values):
        return Status()

    monkeypatch.setattr(inference, "stt_status", status)
    said = asyncio.run(linked_devices.voice(object(), None, {}, "owner"))
    assert said == {"text": "hello"}
    assert (given["engine"], given["model"]) == ("gguf", "small")
    assert wanted and wanted <= set(given)
    assert not any(isinstance(value, Param) for value in given.values())


def test_speech_goes_to_a_voice_model_that_is_there():
    from routes.linked_devices import _voice_choice

    def engine(*downloaded, loaded=None, available=True, usual=None):
        return {"available": available, "loaded_model": loaded, "downloaded_models": list(downloaded),
                "default_model": usual}

    assert _voice_choice({}, None) is None
    assert _voice_choice({"transformers": engine("small", available=False), "gguf": engine()}, None) is None
    assert _voice_choice({"transformers": engine("small"), "gguf": engine("base", "small", usual="small")}, None) \
        == ("gguf", "small")
    # The one that is running needs no more memory.
    assert _voice_choice({"gguf": engine("small"), "mtmd": engine("asr", loaded="asr")}, None) == ("mtmd", "asr")
    # A model that knows only English is for English.
    assert _voice_choice({"gguf": engine("base.en")}, "de-DE") is None
    assert _voice_choice({"gguf": engine("base.en")}, "en-US") == ("gguf", "base.en")


def test_a_running_model_goes_by_its_name_not_its_path(monkeypatch):
    from core.linked_devices import turns

    snapshot = r"C:\Users\someone\.cache\huggingface\hub\models--unsloth--SmolLM2-135M-Instruct-GGUF\snapshots\9e6855bc"
    for path, shown, name in (
        (snapshot, "unsloth/SmolLM2-135M-Instruct-GGUF", "SmolLM2-135M-Instruct-GGUF"),
        (r"D:\models\Qwen4-35B-Q4_K_M.gguf", "Qwen4-35B-Q4_K_M", "Qwen4-35B-Q4_K_M"),
    ):
        monkeypatch.setattr(turns, "loaded_model", lambda path = path: {"id": path, "gguf": True})
        seen = turns.running_model()
        assert (seen["id"], seen["name"]) == (shown, name)
        assert "someone" not in json.dumps(seen)
    monkeypatch.setattr(turns, "loaded_model", lambda: None)
    assert turns.running_model() is None


def test_a_chats_head_names_its_model_without_a_path():
    from core.linked_devices import overview

    def model(name):
        return overview.thread_head({"id": "t", "modelId": name}, None)["model"]

    assert model(r"C:\Users\someone\models\Qwen4-35B-Q4_K_M.gguf") == "Qwen4-35B-Q4_K_M"
    assert model("unsloth/Qwen4-35B-GGUF") == "unsloth/Qwen4-35B-GGUF"
    # A connection's id goes back to the computer as it is.
    assert model("external::ab12::openai%2Fgpt-5") == "external::ab12::openai%2Fgpt-5"
    assert model(None) == ""


def test_the_list_says_that_an_answer_was_stopped():
    from core.linked_devices import overview
    from storage import studio_db

    thread, message = turns.save_user_message(_turn(text = "Go"))
    answer = {
        "id": "answer-0001", "threadId": thread["id"], "parentId": message["id"], "role": "assistant",
        "content": [{"type": "text", "text": "I began"}], "createdAt": message["createdAt"] + 1,
    }

    def row(metadata):
        studio_db.upsert_chat_message({**answer, "metadata": metadata})
        [found] = overview.home(overview.RunWatch())["threads"]
        return found

    assert "stopped" not in row({})
    # The way chat_generation_runs_db marks it.
    assert row({"incomplete": {"reason": "cancelled"}})["stopped"] is True
    assert "stopped" not in row({"incomplete": {"reason": "length"}})


def test_a_stopped_answer_asks_nothing_any_more():
    from core.linked_devices import view

    message = {
        "id": "answer-0001", "threadId": "chat-0001", "role": "assistant", "createdAt": 1,
        "metadata": {"incomplete": {"reason": "cancelled"}},
        "content": [
            {
                "type": "tool-call", "toolCallId": "c0", "toolName": "terminal",
                "args": {"command": "type cart.py"}, "toolApprovalId": "ask-0001",
            }
        ],
    }
    [waiting] = view.message_view(message, running = True)["parts"]
    assert (waiting["state"], waiting["ask"]) == ("ask", "ask-0001")
    [over] = view.message_view(message)["parts"]
    assert over["state"] == "skipped" and "ask" not in over


@pytest.mark.parametrize(
    ("outcome", "state"),
    [("denied", "denied"), ("cancelled", "skipped"), ("expired", "skipped"), ("unattended", "skipped")],
)
def test_only_a_person_denies_a_step(outcome, state):
    from core.linked_devices import view

    part = {
        "type": "tool-call", "toolCallId": "c0", "toolName": "terminal", "args": {"command": "dir"},
        "result": "Not run.", "provenance": {"approval_outcome": outcome},
    }
    assert view._tool(part, False, {"id": "a1", "threadId": "t1"})["state"] == state


@pytest.mark.parametrize(
    ("tool", "result", "state"),
    [
        ("terminal", "Exit code 1:\nnothing to commit", "failed"),
        ("terminal", "Not run: commands only run inside the sandbox that keeps them in this folder.", "failed"),
        ("terminal", "Execution error: the session workdir contains a file hard-linked from outside it", "failed"),
        ("python", "half\nExecution timed out after 300 seconds.", "failed"),
        # What a program that worked printed says nothing about how it went.
        ("python", "Error: 0.02 after 10 rounds, exit code 3 seen twice", "done"),
        ("web_search", "Search failed: no connection", "failed"),
        ("web_search", "How to read exit code 1 in bash", "done"),
        # These never ran, whatever their tool.
        ("edit_file", "Not run: Plan only is on, so nothing may be changed.", "skipped"),
        ("edit_file", {"text": "Not run: Plan only is on, so nothing may be changed."}, "skipped"),
        ("terminal", "Unsloth did not run this call because an identical one had already completed.", "skipped"),
    ],
)
def test_a_failed_step_is_the_same_one_as_on_the_desktop(tool, result, state):
    from core.linked_devices import view

    part = {"type": "tool-call", "toolCallId": "c0", "toolName": tool, "args": {}, "result": result}
    assert view._tool(part, False, {"id": "a1", "threadId": "t1"})["state"] == state


def test_the_window_hears_which_chats_work_and_which_ask():
    from core.linked_devices import overview
    from state import tool_approvals
    from storage import chat_generation_runs_db as runs
    from storage import studio_db

    def start(name):
        studio_db.upsert_chat_thread({"id": name, "title": name, "modelType": "base", "createdAt": 1, "updatedAt": 1})
        studio_db.upsert_chat_message(
            {"id": f"u-{name}", "threadId": name, "parentId": None, "role": "user",
             "content": [{"type": "text", "text": "Hi"}], "createdAt": 1}
        )
        runs.create_run(
            run_id = f"r-{name}", owner_subject = "unsloth", thread_id = name, user_message_id = f"u-{name}",
            assistant_message_id = f"a-{name}", request_payload = {"messages": [{"role": "user", "content": "Hi"}]},
        )

    assert overview.standing() == {}
    start("busy")
    start("asks")
    ask = {"type": "tool_start", "tool_call_id": "c0", "awaiting_confirmation": True, "approval_id": "ok-1"}
    runs.append_events("r-asks", runs.get_worker_token("r-asks"), [("tool_start", ask)])
    # An old question nobody waits for any more is not one.
    assert overview.standing() == {"busy": "working", "asks": "working"}
    slot = tool_approvals.begin_tool_decision("asks", "ok-1")
    assert overview.standing() == {"busy": "working", "asks": "approval"}
    slot["event"].set()
    assert overview.standing() == {"busy": "working", "asks": "working"}
    runs.reconcile_runs(error = "stopped")
    assert overview.standing() == {}


def test_the_list_shows_the_last_words_of_an_answer_no_window_had_open():
    from core.linked_devices import overview
    from storage import chat_generation_runs_db as runs

    thread, message = turns.save_user_message(_turn(text = "Go"))
    runs.create_run(
        run_id = "run-0001", owner_subject = "unsloth", thread_id = thread["id"], user_message_id = message["id"],
        assistant_message_id = "answer-0001", request_payload = {"messages": [{"role": "user", "content": "Go"}]},
    )
    said = {"choices": [{"delta": {"content": "The **total** is right now."}}]}
    runs.append_events("run-0001", runs.get_worker_token("run-0001"), [("chunk", said)])

    def line():
        return overview.home(overview.RunWatch())["threads"][0]["line"]

    assert line() == "The total is right now."
    runs.reconcile_runs(error = "over")
    assert line() == "The total is right now."


def test_a_notification_shows_the_beginning_and_the_question_at_the_end():
    from core.linked_devices.overview import GLANCE_CHARS, glance

    assert glance("**Done.** The total is right.") == "Done. The total is right."
    long = "The Moon pulls the water.\n\n" * 300
    assert glance(long).endswith("…")
    asked = glance(long + "All set. Want me to look up the times?")
    assert asked.startswith("The Moon pulls the water.") and asked.endswith(" … Want me to look up the times?")
    assert len(asked) <= GLANCE_CHARS


def test_a_device_gets_in_where_nobody_ever_set_a_password(tmp_path, monkeypatch):
    """The app signs its own window in, so its owner may never have seen a password page."""
    from fastapi import Depends, FastAPI

    from auth import storage
    from auth.authentication import get_current_subject

    monkeypatch.setattr(gate, "_WRONG_PAUSE_SECONDS", 0)
    monkeypatch.setattr(storage, "DB_PATH", tmp_path / "auth.db")
    monkeypatch.setattr(storage, "_BOOTSTRAP_PW_PATH", tmp_path / ".bootstrap_password")
    monkeypatch.setattr(storage, "_bootstrap_password", None)
    storage.ensure_default_admin()
    assert storage.requires_password_change(storage.DEFAULT_ADMIN_USERNAME)
    app = FastAPI()

    @app.get("/api/linked/me")
    async def me(subject: str = Depends(get_current_subject)) -> dict:
        return {"subject": subject}

    key = box.new_key()
    device = devices.add(
        subject = storage.DEFAULT_ADMIN_USERNAME, name = "Pixel", model = "p", platform = "Android",
        level = "chat", key = key,
    )
    phone = Phone(bytes.fromhex(device["id"]), key)
    salt, sent = phone.ask("GET", "/api/linked/me")
    status, raw = call(gate.DeviceGate(app, "wifi"), sent)
    assert status == 200
    code, body, _ = phone.read(salt, raw)
    assert (code, json.loads(body)) == (200, {"subject": storage.DEFAULT_ADMIN_USERNAME})


def test_titles_of_thoughts_stand_apart_on_the_phone():
    from core.linked_devices.view import separate_titles

    assert separate_titles("**Selecting online mode****Selecting online mode**") == "**Selecting online mode**"
    assert separate_titles("**Reading****Fixing**") == "**Reading**\n\n**Fixing**"
    for plain in ("", "The password is a****b", "**One** and **two**", "**Still wri"):
        assert separate_titles(plain) == plain
