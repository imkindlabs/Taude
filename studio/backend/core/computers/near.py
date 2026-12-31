# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Two devices in the same network that link without a code.

While the window "Add a computer" is open on both, each calls into the network and hears the other. One
is asked to be let in, and both screens show the same number: somebody between the two could pass on
their words, but not make the numbers match. For that the asking side first says a fingerprint of its
key, then hears the other's key, and only then shows its own.

    ask    commit = SHA256(pub A | nonce A)          ->  pub B, nonce B
    show   pub A, nonce A                            ->  ok
    wait                                             ->  waiting | refused | allowed, and the sealed key

A phone does the asking only. It calls, hears who is there, and is never listed itself.

Outside of that window nothing here listens, calls or answers."""

from __future__ import annotations

import asyncio
import hashlib
import hmac
import json
import os
import secrets
import select
import socket
import struct
import threading
import time
from dataclasses import dataclass, field
from typing import Any, Callable, Optional

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

from core.linked_devices import access, box, pairing
from loggers import get_logger

logger = get_logger(__name__)

PATH = "/b/near"
GROUP = "239.255.84.61"
CALL_PORT = 8462
_CALL_SECONDS = 2.0
_HEARD_SECONDS = 9.0
# The window asks every second or two. When it stops, it was closed, or its computer fell asleep.
_LEFT_SECONDS = 20.0
_ASK_SECONDS = 120.0
_MAX_BYTES = 4096
_MAX_HEARD = 40


class NearError(Exception):
    """Carries a short code the window has words for."""


def _clean(text: Any, most: int) -> str:
    return "".join(c for c in str(text or "") if c.isprintable()).strip()[:most]


class _Secret:
    """One side of the agreement."""

    def __init__(self) -> None:
        self._own = X25519PrivateKey.generate()
        self.pub = self._own.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)
        self.nonce = os.urandom(16)
        self.commit = hashlib.sha256(self.pub + self.nonce).digest()

    def agree(self, pub: bytes, nonce: bytes, *, asked: bool) -> tuple[str, bytes]:
        """The number for both screens, and the key for what follows."""
        shared = self._own.exchange(X25519PublicKey.from_public_bytes(pub))
        mine, theirs = self.pub + self.nonce, pub + nonce
        spoken = hashlib.sha256(b"bleep near 1" + (theirs + mine if asked else mine + theirs)).digest()
        number = struct.unpack(">Q", box.derive(shared, spoken, b"number", 8))[0] % 1_000_000
        return f"{number:06d}", box.derive(shared, spoken, b"key")


def _seal(key: bytes, value: dict) -> str:
    nonce = os.urandom(12)
    return (nonce + AESGCM(key).encrypt(nonce, json.dumps(value).encode(), None)).hex()


def _open(key: bytes, sealed: str) -> dict:
    raw = bytes.fromhex(sealed)
    return json.loads(AESGCM(key).decrypt(raw[:12], raw[12:], None))


def _proof(key: bytes, word: str) -> str:
    return hmac.new(key, word.encode(), "sha256").hexdigest()


@dataclass
class _Guest:
    """Somebody who asks to be let in here."""

    session: str
    name: str
    platform: str
    model: str
    kind: str
    commit: bytes
    secret: _Secret
    at: float
    number: Optional[str] = None
    key: bytes = b""
    state: str = "new"
    device: Optional[dict] = None
    sealed: Optional[str] = None


@dataclass
class _Host:
    """Somebody we ask to let us in."""

    id: str
    name: str
    address: str
    number: str = ""
    # asking, waiting, allowed, done, refused, busy, gone, wrong
    state: str = "asking"
    same: bool = False
    computer: Optional[dict] = None
    told: Optional[dict] = None
    changed: asyncio.Event = field(default_factory = asyncio.Event)


class Near:
    def __init__(self) -> None:
        self._lock = threading.RLock()
        self._stop: Optional[threading.Event] = None
        self._seen_at = 0.0
        self._door: Callable[[], Optional[int]] = lambda: None
        self._closed: Callable[[], None] = lambda: None
        self._name = "Computer"
        self._platform = ""
        self.id = ""
        self._heard: dict[str, dict] = {}
        self._guest: Optional[_Guest] = None
        self._host: Optional[_Host] = None
        self._work: Optional[asyncio.Task] = None

    # --- Being open -----------------------------------------------------------------------------

    def is_open(self) -> bool:
        return self._stop is not None

    def open(
        self, *, name: str, platform: str, door: Callable[[], Optional[int]],
        closed: Callable[[], None] = lambda: None, addresses: Callable[[], list[str]],
    ) -> None:
        """Call and listen until nobody looks any more. *door* says at which port we can be asked."""
        with self._lock:
            self._seen_at = time.monotonic()
            self._name, self._platform = name, platform
            if self._stop is not None:
                return
            self._door, self._closed = door, closed
            self.id = secrets.token_hex(8)
            self._heard, self._guest, self._host = {}, None, None
            stop = self._stop = threading.Event()
        threading.Thread(target = self._listen, args = (stop, addresses), name = "taude-near", daemon = True).start()

    def close(self) -> None:
        with self._lock:
            stop, self._stop = self._stop, None
            guest, self._guest = self._guest, None
            self._heard, self._host = {}, None
            work, self._work = self._work, None
            closed = self._closed
        if stop is None:
            return
        stop.set()
        if work is not None and not work.done():
            try:
                work.get_loop().call_soon_threadsafe(work.cancel)
            except RuntimeError:
                pass  # The server itself is stopping.
        self._drop(guest)
        closed()

    @staticmethod
    def _drop(guest: Optional[_Guest]) -> None:
        """Allowed here but never finished over there: a key that nobody holds is of no use."""
        if guest is not None and guest.device is not None and guest.state == "allowed":
            from storage import linked_devices_db as devices

            devices.remove(guest.device["id"])

    def seen(self) -> None:
        self._seen_at = time.monotonic()

    # --- The network ----------------------------------------------------------------------------

    def _words(self) -> bytes:
        return json.dumps(
            {"bleep": 1, "id": self.id, "name": self._name[:60], "platform": self._platform, "port": self._door()}
        ).encode()

    def _sockets(self, addresses: list[str]) -> tuple[Optional[socket.socket], dict[str, socket.socket]]:
        ear = None
        try:
            ear = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            ear.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            if hasattr(socket, "SO_REUSEPORT"):
                ear.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEPORT, 1)
            ear.bind(("", CALL_PORT))
            ear.setblocking(False)
        except OSError as exc:
            # We still hear those who answer our own calls.
            logger.info("Near: cannot listen for calls (%s)", exc)
            if ear is not None:
                ear.close()
            ear = None
        mouths = {}
        for address in addresses:
            try:
                mouth = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                mouth.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
                mouth.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 1)
                mouth.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(address))
                mouth.bind((address, 0))
                mouth.setblocking(False)
                mouths[address] = mouth
                if ear is not None:
                    ear.setsockopt(
                        socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton(GROUP) + socket.inet_aton(address)
                    )
            except OSError as exc:
                logger.info("Near: cannot call from %s (%s)", address, exc)
        return ear, mouths

    def _listen(self, stop: threading.Event, addresses: Callable[[], list[str]]) -> None:
        held: list[str] = []
        ear: Optional[socket.socket] = None
        mouths: dict[str, socket.socket] = {}
        called = 0.0

        def shut() -> None:
            for one in [ear, *mouths.values()]:
                if one is not None:
                    one.close()

        try:
            while not stop.is_set():
                now = time.monotonic()
                if now - self._seen_at > _LEFT_SECONDS:
                    logger.info("Near: nobody looks any more")
                    threading.Thread(target = self.close, daemon = True).start()
                    return
                if now - called >= _CALL_SECONDS:
                    called = now
                    places = addresses()
                    if places != held:
                        shut()
                        held = places
                        ear, mouths = self._sockets(places)
                    for mouth in mouths.values():
                        for target in (GROUP, "255.255.255.255"):
                            self._say(mouth, (target, CALL_PORT))
                ears = [one for one in [ear, *mouths.values()] if one is not None]
                if not ears:
                    stop.wait(0.5)
                    continue
                try:
                    ready, _, _ = select.select(ears, [], [], 0.4)
                except OSError:
                    held = []
                    called = 0.0
                    continue
                for one in ready:
                    self._hear(one, answer = one is ear, mouths = mouths)
        except Exception:  # noqa: BLE001 - finding others must not take anything else down
            logger.exception("Near stopped")
        finally:
            shut()

    def _say(self, mouth: socket.socket, target: tuple[str, int]) -> None:
        try:
            mouth.sendto(self._words(), target)
        except OSError:
            pass  # This network has no multicast, or is just going away.

    def _hear(self, one: socket.socket, *, answer: bool, mouths: dict[str, socket.socket]) -> None:
        try:
            raw, source = one.recvfrom(_MAX_BYTES)
            told = json.loads(raw)
            if told["bleep"] == 1 and told.get("kind") == "phone":
                # The network's own way back: whichever of our addresses reaches that phone is the one it learns.
                if answer:
                    one.sendto(self._words(), source)
                return
            port = told["port"]
            if told["bleep"] != 1 or told["id"] == self.id or not isinstance(port, int) or not 0 < port < 65536:
                return
            who = str(told["id"])
            if len(who) != 16 or int(who, 16) < 0:
                return
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            return
        with self._lock:
            if who not in self._heard and len(self._heard) >= _MAX_HEARD:
                return
            before = self._heard.get(who)
            self._heard[who] = {
                "id": who, "name": _clean(told.get("name"), 60) or "Computer",
                "platform": _clean(told.get("platform"), 20), "address": f"http://{source[0]}:{port}",
                "at": time.monotonic(),
            }
        # A firewall over there may keep calls out, but lets in the answer to its own.
        if answer and (before is None or time.monotonic() - before["at"] > _CALL_SECONDS / 2):
            for mouth in list(mouths.values()):
                self._say(mouth, source)

    # --- What the window shows ------------------------------------------------------------------

    def state(self) -> dict:
        now = time.monotonic()
        with self._lock:
            self._heard = {k: v for k, v in self._heard.items() if now - v["at"] < _HEARD_SECONDS}
            guest, host = self._guest, self._host
            if guest is not None and now - guest.at > _ASK_SECONDS and guest.state in ("new", "shown"):
                guest = self._guest = None
            found = sorted(self._heard.values(), key = lambda one: (one["name"].casefold(), one["id"]))
        return {
            "open": self.is_open(),
            "found": [{key: one[key] for key in ("id", "name", "platform")} for one in found],
            "guest": None if guest is None or guest.number is None else {
                "session": guest.session, "name": guest.name, "platform": guest.platform, "kind": guest.kind,
                "number": guest.number, "state": guest.state,
            },
            "host": None if host is None else {
                "id": host.id, "name": host.name, "number": host.number, "state": host.state, "same": host.same,
                "computer": host.computer["id"] if host.computer else None,
            },
        }

    # --- Being asked ----------------------------------------------------------------------------

    def answer(self, told: dict, told_to_device: Callable[[], dict]) -> dict:
        """What a stranger on the network gets to hear. Every step is checked, and only one is let in at a time."""
        step = told.get("do")
        now = time.monotonic()
        with self._lock:
            guest = self._guest
            if step == "ask":
                if guest is not None and guest.state in ("new", "shown", "allowed") and now - guest.at < _ASK_SECONDS:
                    # One that never came back with its key makes room at once.
                    if guest.state != "new" or now - guest.at < 10:
                        raise NearError("busy")
                commit = bytes.fromhex(str(told["commit"]))
                if len(commit) != 32:
                    raise NearError("bad")
                guest = self._guest = _Guest(
                    session = secrets.token_hex(16), name = _clean(told.get("name"), 60) or "Computer",
                    platform = _clean(told.get("platform"), 20), model = _clean(told.get("model"), 60),
                    kind = "phone" if told.get("kind") == "phone" else "computer",
                    commit = commit, secret = _Secret(), at = now,
                )
                return {"session": guest.session, "pub": guest.secret.pub.hex(), "nonce": guest.secret.nonce.hex()}
            if guest is None or not hmac.compare_digest(str(told.get("session") or ""), guest.session):
                raise NearError("gone")
            if step == "show":
                pub, nonce = bytes.fromhex(str(told["pub"])), bytes.fromhex(str(told["nonce"]))
                if guest.state != "new" or not hmac.compare_digest(hashlib.sha256(pub + nonce).digest(), guest.commit):
                    self._guest = None
                    raise NearError("wrong")
                guest.number, guest.key = guest.secret.agree(pub, nonce, asked = True)
                guest.state = "shown"
                return {"ok": True}
            if not guest.key or not hmac.compare_digest(str(told.get("proof") or ""), _proof(guest.key, str(step))):
                raise NearError("wrong")
            if step == "wait":
                if guest.state == "allowed" and guest.sealed is None:
                    device = guest.device
                    assert device is not None
                    guest.sealed = _seal(guest.key, {**device["told"], **told_to_device(), "platform": self._platform})
                return {"state": guest.state, "sealed": guest.sealed}
            if step == "done":
                guest.state = "done"
                return {"ok": True}
            if step == "stop":
                self._drop(guest)
                self._guest = None
                return {"ok": True}
        raise NearError("bad")

    def allow(self, session: str, level: Optional[str], subject: str) -> None:
        """The person here looked at the number. *level* None is a no."""
        from storage import linked_devices_db as devices

        with self._lock:
            guest = self._guest
            if guest is None or guest.session != session or guest.state != "shown":
                raise NearError("gone")
            if level is None:
                guest.state = "refused"
                return
            level = access.ALL if guest.kind == "computer" else level
            if guest.kind == "phone" and level not in access.LEVELS:
                raise NearError("bad")
            key = box.new_key()
            made = devices.add(
                subject = subject, name = guest.name, model = guest.model, platform = guest.platform, level = level, key = key,
            )
            guest.device = {**made, "told": {"id": made["id"], "key": pairing.b64(key), "level": level}}
            guest.state = "allowed"

    def forget_guest(self) -> None:
        with self._lock:
            if self._guest is not None and self._guest.state in ("done", "refused"):
                self._guest = None

    # --- Asking ---------------------------------------------------------------------------------

    async def ask(self, who: str, keep: Callable[[dict, list[str]], dict]) -> None:
        with self._lock:
            found = self._heard.get(who)
            if found is None:
                raise NearError("gone")
            if self._work is not None and not self._work.done():
                self._work.cancel()
            host = self._host = _Host(id = who, name = found["name"], address = found["address"])
        self._work = asyncio.ensure_future(self._ask(host, keep))

    async def _ask(self, host: _Host, keep: Callable[[dict, list[str]], dict]) -> None:
        from core.computers.line import _http

        async def say(**told: Any) -> dict:
            reply = await _http().post(host.address + PATH, json = told, timeout = 8)
            if reply.status_code != 200:
                raise NearError("gone")
            said = reply.json()
            if said.get("error"):
                raise NearError(str(said["error"]))
            return said

        secret = _Secret()
        session = ""
        key = b""
        finished = False
        try:
            said = await say(
                do = "ask", name = self._name, platform = self._platform, kind = "computer", commit = secret.commit.hex()
            )
            session = said["session"]
            number, key = secret.agree(bytes.fromhex(said["pub"]), bytes.fromhex(said["nonce"]), asked = False)
            await say(do = "show", session = session, pub = secret.pub.hex(), nonce = secret.nonce.hex())
            host.number, host.state = number, "waiting"
            until = time.monotonic() + _ASK_SECONDS
            while time.monotonic() < until:
                if host.told is None:
                    said = await say(do = "wait", session = session, proof = _proof(key, "wait"))
                    if said["state"] == "refused":
                        host.state = "refused"
                        return
                    if said["state"] == "allowed":
                        host.told, host.state = _open(key, said["sealed"]), "allowed"
                if host.told is not None and host.same:
                    host.computer = await asyncio.to_thread(keep, host.told, [host.address])
                    finished = True
                    await say(do = "done", session = session, proof = _proof(key, "done"))
                    host.state = "done"
                    return
                try:
                    await asyncio.wait_for(host.changed.wait(), 0.8)
                    host.changed.clear()
                except asyncio.TimeoutError:
                    pass
            host.state = "gone"
        except NearError as problem:
            host.state = "done" if finished else str(problem)
        except (KeyError, ValueError, TypeError, InvalidTag):
            host.state = "wrong"
        except asyncio.CancelledError:
            raise
        except Exception as exc:  # noqa: BLE001 - said on the screen
            logger.info("Near: %s stopped answering (%s)", host.name, exc)
            host.state = "done" if finished else "gone"
        finally:
            if session and key and not finished:
                try:
                    await asyncio.shield(say(do = "stop", session = session, proof = _proof(key, "stop")))
                except BaseException:  # noqa: BLE001 - it notices by itself
                    pass

    def same(self, same: bool) -> None:
        """The person here compared the numbers."""
        with self._lock:
            host = self._host
            if host is None:
                raise NearError("gone")
            if same:
                host.same = True
                host.changed.set()
                return
            self._host = None
            if self._work is not None:
                self._work.cancel()


near = Near()
