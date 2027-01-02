# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The calling end of the sealed line that ``core.linked_devices.gate`` answers.

A computer can have several addresses: on this Wi-Fi, through a tunnel, at the end of an SSH
connection. The one that worked last is tried first, and the others when it is gone."""

from __future__ import annotations

import asyncio
import json
import time
from typing import AsyncIterator, Optional

import httpx

from core.linked_devices import box, direct, note, pairing
from core.linked_devices.gate import PATH
from loggers import get_logger
from storage import computers_db
from utils.taude_version import age

logger = get_logger(__name__)

_CONNECT_SECONDS = 4.0
_HELLO_SECONDS = 8.0
# A streamed answer can be silent for minutes while a model reads.
_READ_SECONDS = 15 * 60.0
_NOTE_AGAIN_SECONDS = 60.0


class Unreachable(Exception):
    """No address answered. The other computer is off, asleep or on another network."""


class SignIn(Unreachable):
    """The way there is an SSH connection that asks for something, and it asked nobody."""


class NotLinked(Exception):
    """Somebody answered, but not to this key: the link was taken away over there."""


class WrongCode(NotLinked):
    """A code that was made for a phone."""


class CutOff(Exception):
    """The answer stopped before its end."""


class Answer:
    """What came back. ``pieces`` is the body as it arrives; close it when it is no longer wanted."""

    def __init__(self, status: int, headers: dict, pieces: AsyncIterator[bytes], reply: httpx.Response) -> None:
        self.status = status
        self.headers = headers
        self.pieces = pieces
        self._reply = reply

    async def close(self) -> None:
        await self._reply.aclose()

    async def read(self) -> bytes:
        try:
            return b"".join([piece async for piece in self.pieces])
        finally:
            await self.close()

    async def json(self) -> dict:
        return json.loads(await self.read() or b"null")


_client: Optional[httpx.AsyncClient] = None
_client_loop: Optional[asyncio.AbstractEventLoop] = None


def _http() -> httpx.AsyncClient:
    """One for all: a kept connection saves a round trip on every request."""
    global _client, _client_loop
    loop = asyncio.get_running_loop()
    if _client is None or _client_loop is not loop:
        _client = httpx.AsyncClient(
            timeout = httpx.Timeout(_READ_SECONDS, connect = _CONNECT_SECONDS),
            limits = httpx.Limits(max_connections = 200, max_keepalive_connections = 20, keepalive_expiry = 60),
            # A proxy meant for the internet would not find a computer in the next room.
            trust_env = False,
        )
        _client_loop = loop
    return _client


async def _frames(opener: box.Opener, raw: AsyncIterator[bytes], first: list) -> AsyncIterator[tuple[int, bytes]]:
    for frame in first:
        yield frame
    async for piece in raw:
        for frame in opener.feed(piece):
            yield frame


async def ask(
    address: str, device_id: bytes, key: bytes, method: str, target: str, *,
    headers: Optional[dict] = None, body: Optional[AsyncIterator[bytes]] = None, clock: int = 0,
    timeout: Optional[float] = None,
) -> Answer:
    """One sealed request to one address."""
    salt = box.new_salt()
    sealer = box.Sealer(box.ask_key(key, salt))
    head = {"m": method, "p": target, "t": int(time.time() * 1000) + clock, "h": headers or {}}

    async def sealed() -> AsyncIterator[bytes]:
        yield box.ask_header(device_id, salt) + sealer.frame(box.HEAD, json.dumps(head).encode())
        if body is not None:
            async for piece in body:
                if piece:
                    yield sealer.data(piece)
        yield sealer.frame(box.END)

    client = _http()
    # Without a body it goes out in one piece, which also lets a dead kept connection be replaced.
    content = sealed() if body is not None else b"".join([piece async for piece in sealed()])
    request = client.build_request(
        "POST", address.rstrip("/") + PATH, content = content,
        headers = {"content-type": "application/octet-stream", "accept-encoding": "identity"},
    )
    if timeout is not None:
        request.extensions["timeout"] = httpx.Timeout(timeout, connect = min(timeout, _CONNECT_SECONDS)).as_dict()
    reply = await client.send(request, stream = True)
    try:
        if reply.status_code != 200:
            # The door says the same to every stranger.
            raise NotLinked
        raw = reply.aiter_raw()
        held = b""
        while len(held) < box.SALT_BYTES:
            try:
                held += await anext(raw)
            except StopAsyncIteration:
                raise CutOff from None
        opener = box.Opener(box.answer_key(key, salt, held[: box.SALT_BYTES]))
        frames = _frames(opener, raw, list(opener.feed(held[box.SALT_BYTES :])))
        kind, data = await anext(frames)
        if kind != box.HEAD:
            raise NotLinked
        told = json.loads(data)
    except StopAsyncIteration:
        await reply.aclose()
        raise CutOff from None
    except (box.BoxError, ValueError, KeyError):
        # It speaks, but not with this key: another device has this address now.
        await reply.aclose()
        raise NotLinked from None
    except BaseException:
        await reply.aclose()
        raise

    async def pieces() -> AsyncIterator[bytes]:
        try:
            async for kind, data in frames:
                if kind == box.DATA:
                    yield data
                elif kind == box.END:
                    return
            raise CutOff
        except (box.BoxError, httpx.HTTPError) as exc:
            raise CutOff from exc

    return Answer(int(told["s"]), told.get("h") or {}, pieces(), reply)


async def _reached(address: str) -> str:
    """Where to ask: the address itself, or the door here that a direct line has."""
    if not address.startswith(direct.SCHEME):
        return address
    try:
        return await direct.door(address)
    except Exception as exc:  # noqa: BLE001 - whatever iroh says, nobody answered there
        raise CutOff from exc


def places_of(told: dict) -> list[str]:
    """Where a computer says that it can be reached, with its direct line if it has one."""
    places = [a for a in told.get("addresses") or [] if isinstance(a, str) and a.startswith(("http://", "https://"))]
    line = told.get("direct")
    return [*places, line] if isinstance(line, str) and line.startswith(direct.SCHEME) else places


class Computer:
    """One linked computer and the way to it."""

    def __init__(self, row: dict, key: bytes) -> None:
        self.id: str = row["id"]
        self.key = key
        self.name: str = row["name"]
        self.addresses: list[str] = list(row["addresses"])
        self.ssh: Optional[dict] = row["ssh"]
        self.good: Optional[str] = None
        self.clock = 0
        self.problem: Optional[str] = None
        # What its Taude is to this one: older, newer or same. None until it said hello.
        self.age: Optional[str] = None
        self._told_at = 0.0
        self._noted_at = -_NOTE_AGAIN_SECONDS
        self._finding: Optional[asyncio.Task] = None

    async def _try(self, address: str) -> str:
        """Say hello there: it proves the key, sets the clock and tells the addresses of today. The address that
        answered is another one for a direct line, which has a door here."""
        address = await _reached(address)
        for _ in range(2):
            answer = await ask(
                address, bytes.fromhex(self.id), self.key, "GET", "/api/linked/hello", clock = self.clock,
                timeout = _HELLO_SECONDS,
            )
            told = await answer.json()
            if answer.status == 425 and told.get("code") == "clock":
                self.clock = int(told["now"]) - int(time.time() * 1000)
                continue
            break
        if answer.status != 200:
            raise NotLinked
        self.good = address
        self._told_at = time.monotonic()
        await asyncio.to_thread(self._remember, told)
        return address

    def _remember(self, told: dict) -> None:
        places = places_of(told)
        # An address that is gone today can be back tomorrow, at home or at work.
        known = list(dict.fromkeys([*places, *self.addresses]))[:12] if not self.ssh else self.addresses
        changed = known if known != self.addresses else None
        self.addresses = known
        self.age = age(told.get("version"))
        computers_db.update(self.id, addresses = changed, seen = True)

    async def _find(self) -> str:
        if self.ssh is not None:
            from core.computers import ssh

            # The connection can be alive while the server at its end was restarted on another port.
            for again in (False, True):
                address = await ssh.address_of(self, again = again)
                try:
                    await self._try(address)
                    return address
                except (httpx.HTTPError, CutOff):
                    continue
            raise Unreachable
        order = [a for a in dict.fromkeys([self.good, *self.addresses]) if a]
        address, refused = await self._first(order)
        if address is None:
            address, refused_too = await self._first([a for a in await self._noted() if a not in order])
            refused = refused or refused_too
        if address is None:
            raise NotLinked if refused else Unreachable
        self.good = address
        return address

    async def _noted(self) -> list[str]:
        """It may have restarted while this one was not connected: then a note says where it is now."""
        if time.monotonic() - self._noted_at < _NOTE_AGAIN_SECONDS:
            return []
        # Notes are only written by a computer that lets its devices in from anywhere.
        if not any(address.startswith("https://") for address in self.addresses):
            return []
        self._noted_at = time.monotonic()
        return await asyncio.to_thread(note.look, self.key)

    async def _first(self, order: list[str]) -> tuple[Optional[str], bool]:
        """The address that answers first, and whether somebody there did not know this computer."""
        refused = False
        # All at once: an address of another network takes seconds to say nothing.
        waiting = {asyncio.ensure_future(self._try(address)) for address in order}
        try:
            while waiting:
                done, _ = await asyncio.wait(waiting, return_when = asyncio.FIRST_COMPLETED)
                for task in done:
                    waiting.discard(task)
                    problem = task.exception()
                    if problem is None:
                        return task.result(), refused
                    refused = refused or isinstance(problem, NotLinked)
        finally:
            for task in waiting:
                task.cancel()
        return None, refused

    async def reach(self, *, again: bool = False) -> str:
        """An address that works. Many requests at once look for it only once."""
        if self.good is not None and not again:
            return self.good
        if self._finding is None or self._finding.done():
            self._finding = asyncio.ensure_future(self._find())
        try:
            address = await asyncio.shield(self._finding)
        except (Unreachable, NotLinked) as problem:
            self.good = None
            self.problem = (
                "not_linked" if isinstance(problem, NotLinked)
                else "sign_in" if isinstance(problem, SignIn) else "unreachable"
            )
            raise
        self.problem = None
        return address

    async def call(
        self, method: str, target: str, *, headers: Optional[dict] = None,
        body: Optional[AsyncIterator[bytes]] = None, timeout: Optional[float] = None,
    ) -> Answer:
        """Ask it something. What only reads is asked a second time when the way there has changed."""
        address = await self.reach()
        for last in (False, True):
            try:
                answer = await ask(
                    address, bytes.fromhex(self.id), self.key, method, target, headers = headers, body = body,
                    clock = self.clock, timeout = timeout,
                )
                if answer.status == 425:
                    told = await answer.json()
                    # The clock was set right by the hello, so this is a computer that just woke up.
                    if told.get("code") == "clock" and not last and body is None:
                        self.clock = int(told["now"]) - int(time.time() * 1000)
                        continue
                    raise Unreachable
                return answer
            except (httpx.TransportError, CutOff, NotLinked) as problem:
                self.good = None
                # A message must not arrive twice, so it goes again only if it surely never left.
                left = not isinstance(problem, (httpx.ConnectError, httpx.ConnectTimeout))
                if last or left and method not in ("GET", "HEAD"):
                    raise Unreachable from None
                address = await self.reach()
        raise Unreachable

    async def hello(self) -> bool:
        """Whether it can be used now."""
        try:
            await self.reach(again = time.monotonic() - self._told_at > 5)
            return True
        except (Unreachable, NotLinked):
            return False


_known: dict[str, Computer] = {}


def _load(computer_id: str) -> Optional[Computer]:
    row = computers_db.get(computer_id)
    key = computers_db.key_of(computer_id) if row is not None else None
    return Computer(row, key) if row is not None and key is not None else None


async def get(computer_id: str) -> Optional[Computer]:
    found = _known.get(computer_id)
    if found is None:
        found = await asyncio.to_thread(_load, computer_id)
        if found is not None:
            found = _known.setdefault(computer_id, found)
    return found


def forget(computer_id: str) -> Optional[Computer]:
    return _known.pop(computer_id, None)


async def link(addresses: list[str], code: str, *, name: str, platform: str) -> dict:
    """Use the code shown on the other computer. Returns what it calls us, our key and where it is."""
    pairing_id, key = await asyncio.to_thread(pairing.keys_for, pairing.clean_code(code))
    nonce = box.new_salt()
    told = json.dumps({"nonce": nonce.hex(), "name": name, "kind": "computer", "platform": platform}).encode()

    async def body() -> AsyncIterator[bytes]:
        yield told

    problem: Exception = Unreachable()
    for address in addresses:
        clock = 0
        try:
            address = await _reached(address)
        except CutOff:
            continue
        for _ in range(2):
            try:
                answer = await ask(address, pairing_id, key, "POST", "/link", body = body(), clock = clock, timeout = 20)
                said = await answer.json()
            except (httpx.HTTPError, CutOff):
                break
            except NotLinked as exc:
                problem = exc
                break
            if answer.status == 425 and said.get("code") == "clock":
                clock = int(said["now"]) - int(time.time() * 1000)
                continue
            if answer.status == 200:
                return said
            problem = WrongCode() if said.get("code") == "phone_code" else NotLinked()
            break
    raise problem


