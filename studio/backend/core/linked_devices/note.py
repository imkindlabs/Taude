# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""A sealed note that says where this computer is today, for its devices that are far away.

The tunnel has another address each time it opens. A device that is connected hears about it; one that was
away when the computer restarted would look for it where it is no longer. So while the way in from anywhere
is open, the address also lies on public servers for small signed notes (https://pkarr.org), which pass it
on to each other. Every device has a place there of its own, made from its key: nobody else can tell whose
it is, read it or write to it. The servers see this computer's internet address, as every server does."""

from __future__ import annotations

import base64
import json
import os
import struct
import threading
import time
from typing import Callable, Iterable, Optional

import httpx
from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

from core.linked_devices import box
from loggers import get_logger

logger = get_logger(__name__)

SERVERS = ("https://pkarr.pubky.app", "https://pkarr.pubky.org")

_SALT = b"bleep device note 1"
_LETTERS = "ybndrfg8ejkmcpqxot1uwisza345h769"
_NONCE_BYTES = 12
_SIGNATURE_BYTES = 64
_HEAD_BYTES = _SIGNATURE_BYTES + 8
# A note is less than 1000 bytes, and base64, the seal and the frame around it take their part.
_MAX_WORDS = 600
_TTL_SECONDS = 300
_TIMEOUT_SECONDS = 15.0
# The servers forget a note after some hours.
_AGAIN_SECONDS = 50 * 60.0
_PAUSES = (20.0, 60.0, 300.0, 900.0)
_LOOK_SECONDS = 60.0


def _pen(key: bytes) -> Ed25519PrivateKey:
    return Ed25519PrivateKey.from_private_bytes(box.derive(key, _SALT, b"place"))


def _seal(key: bytes) -> AESGCM:
    return AESGCM(box.derive(key, _SALT, b"words"))


def place(key: bytes) -> str:
    """Where the notes for the device with this key lie: a public key, written the way the servers want it."""
    raw = _pen(key).public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)
    # 256 bits in fives: the last letter is filled up with zeros.
    number = int.from_bytes(raw, "big") << 4
    return "".join(_LETTERS[number >> shift & 31] for shift in range(255, -1, -5))


def _packet(name: str, words: bytes) -> bytes:
    """The only shape the servers take: an answer of the DNS with one TXT record."""
    labels = b"".join(bytes((len(label),)) + label.encode("ascii") for label in ("_bleep", name)) + b"\0"
    text = base64.urlsafe_b64encode(words).rstrip(b"=")
    strings = b"".join(bytes((len(part),)) + part for part in (text[i : i + 255] for i in range(0, len(text), 255)))
    return (
        struct.pack(">HHHHHH", 0, 0x8000, 0, 1, 0, 0)
        + labels + struct.pack(">HHIH", 16, 1, _TTL_SECONDS, len(strings)) + strings
    )


def _words(packet: bytes) -> bytes:
    at = 12
    while packet[at]:
        at += packet[at] + 1
    size = struct.unpack_from(">H", packet, at + 9)[0]
    at += 11
    text, end = b"", at + size
    while at < end:
        text += packet[at + 1 : at + 1 + packet[at]]
        at += packet[at] + 1
    return base64.urlsafe_b64decode(text + b"=" * (-len(text) % 4))


def write(key: bytes, addresses: Iterable[str], number: int) -> bytes:
    """The note as a server takes it. Of two notes the one with the higher ``number`` counts."""
    kept: list[str] = []
    for address in addresses:
        if len(json.dumps({"a": [*kept, address]})) > _MAX_WORDS:
            break
        kept.append(address)
    nonce = os.urandom(_NONCE_BYTES)
    packet = _packet(place(key), nonce + _seal(key).encrypt(nonce, json.dumps({"a": kept}).encode(), None))
    signed = f"3:seqi{number}e1:v{len(packet)}:".encode() + packet
    return _pen(key).sign(signed) + struct.pack(">Q", number) + packet


def read(key: bytes, note: bytes) -> tuple[int, list[str]]:
    """What a note says, and its number. A ``ValueError`` when it is not one for this key."""
    try:
        number = struct.unpack_from(">Q", note, _SIGNATURE_BYTES)[0]
        words = _words(note[_HEAD_BYTES :])
        told = json.loads(_seal(key).decrypt(words[:_NONCE_BYTES], words[_NONCE_BYTES :], None))
        return number, [a for a in told["a"] if isinstance(a, str) and a.startswith(("http://", "https://"))]
    except (InvalidTag, IndexError, struct.error, KeyError, TypeError) as problem:
        raise ValueError("not a note for this key") from problem


def look(key: bytes) -> list[str]:
    """The addresses in the newest note for this key, or nothing."""
    where = place(key)
    found: tuple[int, list[str]] = (0, [])
    with httpx.Client(timeout = _TIMEOUT_SECONDS) as web:
        for server in SERVERS:
            try:
                reply = web.get(f"{server}/{where}")
                if reply.status_code == 200:
                    found = max(found, read(key, reply.content))
            except (httpx.HTTPError, ValueError):
                continue
    return found[1]


def _leave(web: httpx.Client, server: str, key: bytes, addresses: list[str]) -> bool:
    url = f"{server}/{place(key)}"
    number = int(time.time() * 1_000_000)
    try:
        said = web.put(url, content = write(key, addresses, number)).status_code
        if said == 409:
            # This computer's clock was ahead once, or the other server passed on the note of a moment ago.
            there = web.get(url)
            if there.status_code != 200 or len(there.content) < _HEAD_BYTES:
                return False
            before = struct.unpack_from(">Q", there.content, _SIGNATURE_BYTES)[0]
            if before >= 1 << 63:
                return False
            said = web.put(url, content = write(key, addresses, max(before + 1, number))).status_code
    except httpx.HTTPError as problem:
        logger.info("Linked devices: no note at %s (%s)", server, type(problem).__name__)
        return False
    if said >= 300:
        logger.info("Linked devices: no note at %s (%s)", server, said)
    return said < 300


def leave(keys: Iterable[bytes], addresses: list[str]) -> bool:
    """A note for each device on every server. True when each device has one on some server."""
    whole = True
    with httpx.Client(timeout = _TIMEOUT_SECONDS) as web:
        for key in keys:
            whole = any([_leave(web, server, key, addresses) for server in SERVERS]) and whole
    return whole


class Notes:
    """Leaves notes for as long as it runs: at once when ``moved`` is called, and again before they are
    forgotten. ``where`` gives today's addresses, and nothing while there is no way in from anywhere."""

    def __init__(self, keys: Callable[[], list[bytes]], where: Callable[[], list[str]]) -> None:
        self._keys = keys
        self._where = where
        self._ended = threading.Event()
        self._stirred = threading.Event()
        self._thread = threading.Thread(target = self._keep, name = "linked-devices-notes", daemon = True)
        self._thread.start()

    def moved(self) -> None:
        self._stirred.set()

    def stop(self) -> None:
        self._ended.set()
        self._stirred.set()

    def _keep(self) -> None:
        due: Optional[float] = None
        failed = 0
        while True:
            # By the clock on the wall and in short steps: a computer that slept is late the moment it wakes.
            stirred = self._stirred.wait(_LOOK_SECONDS if due is None else min(_LOOK_SECONDS, max(0.0, due - time.time())))
            self._stirred.clear()
            if self._ended.is_set():
                return
            if stirred:
                failed = 0
            elif due is None or time.time() < due:
                continue
            try:
                addresses = self._where()
                if not addresses:
                    due = None
                    continue
                done = leave(self._keys(), addresses)
            except Exception:  # noqa: BLE001 - tried again below
                logger.warning("Linked devices: the note was not left", exc_info = True)
                done = False
            failed = 0 if done else failed + 1
            due = time.time() + (_AGAIN_SECONDS if done else _PAUSES[min(failed, len(_PAUSES)) - 1])
