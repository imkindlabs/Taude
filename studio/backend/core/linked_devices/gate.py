# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The only door a linked device has. It is served on its own port, and it answers one address.

Whoever cannot seal a request with a linked device's key, or with the code on this computer's screen,
gets the same empty 404 for everything, so the port says nothing about what is behind it. An opened
request is checked against ``access`` and handed to the app as the owner's; the reply is sealed as it
is written, so a streamed answer arrives word by word."""

from __future__ import annotations

import asyncio
import json
import re
import threading
import time
from collections import OrderedDict
from contextlib import contextmanager
from datetime import timedelta
from typing import Any, Awaitable, Callable, Iterator, Optional
from urllib.parse import urlsplit

from core.linked_devices import access, box, pairing
from loggers import get_logger
from storage import linked_devices_db as devices

logger = get_logger(__name__)

PATH = "/b/1"
DEVICE_STATE = "linked_device"
LINE_STATE = "linked_device_line"
# The way of a computer that signed in here over SSH, so it comes out of the loopback of this one.
SSH = "ssh"
CLOCK_MS = 10 * 60 * 1000
MAX_BODY_BYTES = 200 * 1024 * 1024
_SEEN_MAX = 50_000
_TOKEN_MINUTES = 10
_WRONG_PAUSE_SECONDS = 0.2
_HEADER_NAME = re.compile(r"[a-z0-9-]{1,80}")
_PACKED_TYPES = ("application/json", "text/", "application/x-ndjson")

Receive = Callable[[], Awaitable[dict]]
Send = Callable[[dict], Awaitable[None]]


class _Seen:
    """Salts already used, so a recorded request cannot be played again while its clock is good."""

    def __init__(self) -> None:
        self._salts: "OrderedDict[bytes, float]" = OrderedDict()

    def fresh(self, salt: bytes) -> bool:
        now = time.monotonic()
        edge = now - 2 * CLOCK_MS / 1000
        while self._salts and (
            len(self._salts) >= _SEEN_MAX or next(iter(self._salts.values())) < edge
        ):
            self._salts.popitem(last = False)
        if salt in self._salts:
            return False
        self._salts[salt] = now
        return True


# One for every door: what was recorded at one must not open another.
_seen = _Seen()


class _Refused(Exception):
    pass


class Line:
    """One request being answered. The list and an open chat each stay open for hours."""

    def __init__(self, device_id: str, door: "DeviceGate") -> None:
        self.device_id = device_id
        self.door = door
        self.listens = False
        self.cut = False
        self._loop = asyncio.get_running_loop()
        self._work: Optional[asyncio.Task] = None

    async def run(self, work: Awaitable[None]) -> None:
        self._work = asyncio.ensure_future(work)
        if self.cut:
            self._work.cancel()
        await self._work

    def end(self) -> None:
        def stop() -> None:
            self.cut = True
            if self._work is not None:
                self._work.cancel()

        try:
            self._loop.call_soon_threadsafe(stop)
        except RuntimeError:
            pass  # The loop is gone, and its lines with it.


_lines: set[Line] = set()
_lines_lock = threading.Lock()


@contextmanager
def _line(device_id: str, door: "DeviceGate") -> Iterator[Line]:
    line = Line(device_id, door)
    with _lines_lock:
        _lines.add(line)
    try:
        yield line
    finally:
        with _lines_lock:
            _lines.discard(line)


def cut(
    device_id: Optional[str] = None, *, door: Optional["DeviceGate"] = None,
    listening: bool = False, but: Optional[Line] = None,
) -> int:
    """End what is being answered now, for one device or at one door: a missing key only stops what comes next.
    *listening* leaves out everything but the live lines, which the device opens again by itself."""
    with _lines_lock:
        found = [
            line for line in _lines
            if line is not but
            and (device_id is None or line.device_id == device_id)
            and (door is None or line.door is door)
            and (line.listens or not listening)
        ]
    for line in found:
        line.end()
    return len(found)


class _Asked:
    """One opened request: its head now, its body as it arrives."""

    def __init__(self, receive: Receive, opener: box.Opener, frames: list, more: bool) -> None:
        self._receive = receive
        self._opener = opener
        self._frames = frames
        self._more = more
        self._taken = 0
        self.head: dict = {}
        self.gone = asyncio.Event()

    async def _next(self) -> tuple[int, bytes]:
        while not self._frames:
            if not self._more:
                raise box.BoxError("cut off")
            message = await self._receive()
            if message["type"] == "http.disconnect":
                self.gone.set()
                raise box.BoxError("cut off")
            self._more = bool(message.get("more_body"))
            self._frames.extend(self._opener.feed(message.get("body", b"")))
        return self._frames.pop(0)

    async def begin(self) -> None:
        kind, data = await self._next()
        if kind != box.HEAD:
            raise box.BoxError("no head")
        head = json.loads(data)
        if not isinstance(head, dict):
            raise box.BoxError("bad head")
        self.head = head

    async def body(self) -> dict:
        """The request's body as the app reads one; after it, the app hears when the phone leaves."""
        if self._opener.ended and not self._frames:
            await self.left()
            return {"type": "http.disconnect"}
        try:
            kind, data = await self._next()
        except box.BoxError:
            return {"type": "http.disconnect"}
        if kind == box.END:
            return {"type": "http.request", "body": b"", "more_body": False}
        self._taken += len(data)
        if self._taken > MAX_BODY_BYTES:
            return {"type": "http.disconnect"}
        return {"type": "http.request", "body": data, "more_body": True}

    async def left(self) -> None:
        while not self.gone.is_set():
            message = await self._receive()
            if message["type"] == "http.disconnect":
                self.gone.set()


class _Answer:
    """Seals what the app sends back."""

    def __init__(self, key: bytes, ask_salt: bytes, send: Send) -> None:
        salt = box.new_salt()
        self._sealer = box.Sealer(box.answer_key(key, ask_salt, salt))
        self._salt = salt
        self._send = send
        self._pack = False
        self._started = False

    async def start(self, status: int, headers: dict) -> None:
        kind = headers.get("content-type", "")
        self._pack = kind.startswith(_PACKED_TYPES) and "event-stream" not in kind
        self._started = True
        await self._send(
            {
                "type": "http.response.start",
                "status": 200,
                "headers": [
                    (b"content-type", b"application/octet-stream"),
                    (b"cache-control", b"no-store"),
                    (b"x-accel-buffering", b"no"),
                ],
            }
        )
        head = json.dumps({"s": status, "h": headers}, separators = (",", ":")).encode()
        await self._write(self._salt + self._sealer.frame(box.HEAD, head))

    async def data(self, data: bytes) -> None:
        if data:
            await self._write(self._sealer.data(data, pack = self._pack))

    async def end(self) -> None:
        await self._write(self._sealer.frame(box.END), more = False)

    async def say(self, status: int, body: dict) -> None:
        if self._started:
            return
        await self.start(status, {"content-type": "application/json"})
        await self.data(json.dumps(body).encode())
        await self.end()

    async def cut_off(self) -> None:
        """No END frame: the device sees that this was not the end, asks again, and hears nothing."""
        if not self._started:
            await _nothing(self._send)
            return
        try:
            await asyncio.wait_for(self._write(b"", more = False), 2)
        except asyncio.TimeoutError:
            pass  # It does not read any more. Leaving closes the connection.

    async def _write(self, data: bytes, more: bool = True) -> None:
        await self._send({"type": "http.response.body", "body": data, "more_body": more})


_KEPT_HEADERS = (
    "content-type",
    "content-length",
    "content-disposition",
    "content-range",
    "accept-ranges",
    "etag",
    "retry-after",
    "x-unsloth-chat-revision",
)
_ASKED_HEADERS = ("content-type", "range", "if-none-match", "x-timezone", "x-timezone-offset")
# A linked computer shows the whole window, which reads far more of them. These say who asks, or belong
# to one stretch of the way.
_NEVER_ASKED = frozenset((
    "host", "authorization", "cookie", "origin", "referer", "connection", "keep-alive", "te", "trailer", "upgrade",
    "transfer-encoding", "content-length", "expect", "forwarded", "proxy-authorization", "x-api-key", "x-real-ip",
    "accept-encoding",
))
_NEVER_KEPT = frozenset((
    "set-cookie", "connection", "keep-alive", "transfer-encoding", "upgrade", "trailer", "server", "date",
    "www-authenticate", "vary",
))


class DeviceGate:
    def __init__(self, app: Any, on_linked: Optional[Callable[[dict], None]] = None) -> None:
        self.app = app
        self.route = "wifi"
        self._seen = _seen
        self._on_linked = on_linked

    def via(self, route: str) -> "DeviceGate":
        """The same door under another name, so a device's last way in can be shown."""
        other = DeviceGate(self.app, self._on_linked)
        other.route = route
        return other

    async def __call__(self, scope: dict, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            if scope["type"] == "websocket":
                await receive()
                await send({"type": "websocket.close", "code": 1000})
            return
        if scope["method"] == "POST" and scope["path"] == "/b/near" and self.route == "wifi":
            await _near(receive, send)
            return
        if scope["method"] != "POST" or scope["path"] != PATH:
            await _nothing(send)
            return
        try:
            device_id, salt, first, more = await self._header(receive)
        except (box.BoxError, _Refused, ValueError):
            await asyncio.sleep(_WRONG_PAUSE_SECONDS)
            await _nothing(send)
            return
        # Known before its key is looked up, so a device removed in between is either refused or cut.
        with _line(device_id.hex(), self) as line:
            await self._answer(line, device_id, salt, first, more, scope, receive, send)

    async def _answer(
        self, line: Line, device_id: bytes, salt: bytes, first: bytes, more: bool, scope: dict,
        receive: Receive, send: Send,
    ) -> None:
        try:
            key, device, linking = await asyncio.to_thread(self._holder, device_id)
            if self.route == SSH and (device is None or access.ALL != device["level"] and device["lastRoute"] != SSH):
                # Nobody links here, and a phone from the Wi-Fi has no business on the loopback. One that was let in
                # by ``studio.door`` has: somebody signed in to this computer with it.
                raise _Refused
            opener = box.Opener(box.ask_key(key, salt))
            asked = _Asked(receive, opener, list(opener.feed(first)), more)
            await asked.begin()
        except (box.BoxError, _Refused, ValueError, KeyError):
            await asyncio.sleep(_WRONG_PAUSE_SECONDS)
            await _nothing(send)
            return
        answer = _Answer(key, salt, send)
        sent_at = asked.head.get("t")
        now = int(time.time() * 1000)
        if not isinstance(sent_at, int) or abs(now - sent_at) > CLOCK_MS:
            # Sealed, so only the device learns it: it sets its own clock right and asks again.
            await answer.say(425, {"code": "clock", "now": now})
            return
        if not self._seen.fresh(device_id + salt):
            await _nothing(send)
            return
        if linking is not None:
            await self._link(linking, asked, answer)
            return
        assert device is not None
        await self._forward(line, device, asked, answer, scope)

    @staticmethod
    async def _header(receive: Receive) -> tuple[bytes, bytes, bytes, bool]:
        held = bytearray()
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                raise _Refused
            held += message.get("body", b"")
            more = bool(message.get("more_body"))
            if len(held) >= box.HEADER_BYTES:
                device_id, salt = box.read_ask_header(bytes(held[: box.HEADER_BYTES]))
                return device_id, salt, bytes(held[box.HEADER_BYTES :]), more
            if not more:
                raise _Refused

    @staticmethod
    def _holder(device_id: bytes) -> tuple[bytes, Optional[dict], Optional[pairing.Pairing]]:
        linking = pairing.find(device_id)
        if linking is not None:
            return linking.key, None, linking
        device = devices.get(device_id.hex())
        key = devices.key_of(device_id.hex()) if device is not None else None
        if device is None or key is None:
            raise _Refused
        return key, device, None

    async def _link(self, linking: pairing.Pairing, asked: _Asked, answer: _Answer) -> None:
        """The one thing the code on screen can do."""
        if (asked.head.get("m"), asked.head.get("p")) != ("POST", "/link"):
            await answer.say(403, {"code": "link_first"})
            return
        body = bytearray()
        while (message := await asked.body())["type"] == "http.request":
            body += message["body"]
            if not message["more_body"] or len(body) > 4096:
                break
        try:
            told = json.loads(bytes(body))
            nonce = bytes.fromhex(told["nonce"])
            name = str(told.get("name") or "Phone").strip()[:60] or "Phone"
            model = str(told.get("model") or "")[:80]
            platform = str(told.get("platform") or "")[:40]
            computer = told.get("kind") == "computer"
        except (ValueError, KeyError, TypeError):
            await answer.say(400, {"code": "bad_link"})
            return
        if len(nonce) != 16:
            await answer.say(400, {"code": "bad_link"})
            return
        if computer and linking.level != access.ALL:
            # The person over there said how much a phone may do. That is not a yes to everything.
            await answer.say(409, {"code": "phone_code"})
            return
        level = linking.level if computer or linking.level != access.ALL else access.FULL

        made: list[dict] = []

        def link() -> dict:
            key = box.new_key()
            device = devices.add(
                subject = linking.subject, name = name, model = model, platform = platform,
                level = level, key = key,
            )
            made.append(device)
            return {"id": device["id"], "key": pairing.b64(key), "level": device["level"]}

        given = await asyncio.to_thread(pairing.claim, linking, nonce, link)
        if given is None:
            await answer.say(410, {"code": "used"})
            return
        if made and self._on_linked is not None:
            self._on_linked(made[0])
        from core.linked_devices import link as line

        await answer.say(200, {**given, **await asyncio.to_thread(line.told_to_device)})

    async def _forward(
        self, line: Line, device: dict, asked: _Asked, answer: _Answer, outer: dict
    ) -> None:
        method, target = str(asked.head.get("m") or ""), str(asked.head.get("p") or "")
        split = urlsplit(target)
        if not target.startswith("/") or split.scheme or split.netloc:
            await answer.say(400, {"code": "bad_address"})
            return
        await asyncio.to_thread(devices.seen, device["id"], self.route)
        if not access.may(device["level"], method, split.path):
            needed = access.needed_level(method, split.path)
            await answer.say(403, {"code": "not_allowed", "needs": needed})
            return
        scope = _inner_scope(device, method, split, asked.head, outer, self.app)
        scope["state"][LINE_STATE] = line
        line.listens = split.path.endswith("/live")
        await _run(self.app, scope, line, asked, answer)


async def _run(app: Any, scope: dict, line: Line, asked: _Asked, answer: _Answer) -> None:
    whole = scope["state"][DEVICE_STATE]["level"] == access.ALL
    started = False
    ended = False

    async def send(message: dict) -> None:
        nonlocal started, ended
        if message["type"] == "http.response.start":
            started = True
            sent = {
                name.decode("latin-1").lower(): value.decode("latin-1")
                for name, value in message.get("headers", [])
            }
            if whole:
                kept = {
                    name: value for name, value in sent.items()
                    if name not in _NEVER_KEPT and not name.startswith("access-control-")
                }
            else:
                kept = {name: sent[name] for name in _KEPT_HEADERS if name in sent}
            await answer.start(message["status"], kept)
        elif message["type"] == "http.response.body":
            await answer.data(message.get("body", b""))
            if not message.get("more_body") and not ended:
                ended = True
                await answer.end()

    try:
        await line.run(app(scope, asked.body, send))
    except asyncio.CancelledError:
        if not line.cut:
            raise
        await answer.cut_off()
    except Exception:
        logger.exception("A linked device's request failed")
        if not started:
            await answer.say(500, {"code": "failed"})
        # A cut-off reply has no END frame, so the phone knows to ask again.


def _inner_scope(
    device: dict, method: str, split: Any, head: dict, outer: dict, app: Any
) -> dict:
    from auth.authentication import create_access_token

    # Signed in like the app's own window: its owner may never have set a password, and is not asked for one here.
    token = create_access_token(device["subject"], timedelta(minutes = _TOKEN_MINUTES), desktop = True)
    asked = head.get("h") if isinstance(head.get("h"), dict) else {}
    headers = [
        (b"host", b"127.0.0.1"),
        (b"authorization", f"Bearer {token}".encode("ascii")),
    ]
    names = _ASKED_HEADERS
    if device["level"] == access.ALL:
        names = tuple(
            name for name in asked
            if name == name.lower() and _HEADER_NAME.fullmatch(name)
            and name not in _NEVER_ASKED and not name.startswith(("x-forwarded-", "cf-", "sec-"))
        )[:60]
    for name in names:
        value = asked.get(name)
        if isinstance(value, str) and len(value) <= 4000 and value.isprintable():
            headers.append((name.encode("ascii"), value.encode("latin-1", "ignore")))
    from urllib.parse import unquote

    return {
        "type": "http",
        "asgi": outer.get("asgi", {"version": "3.0"}),
        "http_version": "1.1",
        "method": method,
        "scheme": "http",
        "path": unquote(split.path),
        "raw_path": split.path.encode("ascii", "ignore"),
        "query_string": split.query.encode("ascii", "ignore"),
        "root_path": "",
        "headers": headers,
        "client": ("127.0.0.1", 0),
        "server": ("127.0.0.1", 0),
        "state": {**outer.get("state", {}), DEVICE_STATE: device},
    }


async def _near(receive: Receive, send: Send) -> None:
    """Open words, and only while the person here has the window open that finds others."""
    from core.computers.near import NearError, near
    from core.linked_devices import link

    if not near.is_open():
        await asyncio.sleep(_WRONG_PAUSE_SECONDS)
        await _nothing(send)
        return
    held = bytearray()
    while True:
        message = await receive()
        if message["type"] == "http.disconnect":
            return
        held += message.get("body", b"")
        if len(held) > 4096:
            await _nothing(send)
            return
        if not message.get("more_body"):
            break
    try:
        said = await asyncio.to_thread(near.answer, json.loads(bytes(held)), link.told_to_device)
    except NearError as problem:
        said = {"error": str(problem)}
    except (ValueError, KeyError, TypeError, AttributeError):
        said = {"error": "bad"}
    body = json.dumps(said).encode()
    await send({
        "type": "http.response.start", "status": 200,
        "headers": [(b"content-type", b"application/json"), (b"content-length", str(len(body)).encode())],
    })
    await send({"type": "http.response.body", "body": body})


async def _nothing(send: Send) -> None:
    await send(
        {"type": "http.response.start", "status": 404, "headers": [(b"content-length", b"0")]}
    )
    await send({"type": "http.response.body", "body": b""})
