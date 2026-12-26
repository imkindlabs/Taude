# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Linking a new device. The computer shows a secret as a QR code or a short code to type; whoever
holds it can open the sealed line once, and gets the device's own lasting key through it.

The secret works for one device and a few minutes, is kept in memory only, and is never sent: the
device proves it by sealing with a key made from it."""

from __future__ import annotations

import base64
import hashlib
import hmac
import secrets
import threading
import time
from dataclasses import dataclass, field
from typing import Optional
from urllib.parse import quote

from core.linked_devices import box

LIFETIME_SECONDS = 5 * 60
# No 0/O, 1/I/L or U: a code is read off one screen and typed into another.
CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"
CODE_LENGTH = 16
_CODE_ROUNDS = 200_000
_CODE_SALT = b"bleep device code 1"


@dataclass
class Pairing:
    code: str
    key: bytes
    id: bytes
    level: str
    subject: str
    expires_at: float
    # The device this code linked, so a lost reply can be asked for again by the same phone.
    claimed_by: Optional[bytes] = None
    answer: Optional[dict] = None
    lock: threading.Lock = field(default_factory = threading.Lock)


def clean_code(text: str) -> str:
    return "".join(c for c in text.upper() if c in CODE_ALPHABET)


def shown_code(code: str) -> str:
    return " ".join(code[i : i + 4] for i in range(0, len(code), 4))


def keys_for(code: str) -> tuple[bytes, bytes]:
    """The one-time line's id and key. Stretched, so a recorded request does not reveal the code."""
    stretched = hashlib.pbkdf2_hmac("sha256", code.encode("ascii"), _CODE_SALT, _CODE_ROUNDS, 32)
    return (
        box.derive(stretched, _CODE_SALT, b"id", box.ID_BYTES),
        box.derive(stretched, _CODE_SALT, b"key"),
    )


_lock = threading.Lock()
_open: dict[bytes, Pairing] = {}


def begin(level: str, subject: str) -> Pairing:
    """A new code. The one before it stops working: only the code on screen is good."""
    code = "".join(secrets.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))
    pairing_id, key = keys_for(code)
    pairing = Pairing(code, key, pairing_id, level, subject, time.monotonic() + LIFETIME_SECONDS)
    with _lock:
        _open.clear()
        _open[pairing_id] = pairing
    return pairing


def current() -> Optional[Pairing]:
    with _lock:
        _drop_expired()
        return next(iter(_open.values()), None)


def find(pairing_id: bytes) -> Optional[Pairing]:
    with _lock:
        _drop_expired()
        return _open.get(pairing_id)


def end() -> None:
    with _lock:
        _open.clear()


def _drop_expired() -> None:
    now = time.monotonic()
    for pairing_id in [k for k, p in _open.items() if p.expires_at <= now]:
        del _open[pairing_id]


def claim(pairing: Pairing, phone_nonce: bytes, link) -> Optional[dict]:
    """Run ``link`` for the first device that asks; the same phone asking again gets the same answer."""
    with pairing.lock:
        if pairing.claimed_by is not None:
            same = hmac.compare_digest(pairing.claimed_by, phone_nonce)
            return pairing.answer if same else None
        pairing.answer = link()
        pairing.claimed_by = phone_nonce
        return pairing.answer


def link_text(code: str, addresses: list[str], name: str) -> str:
    """What the QR code holds. It opens the app when a phone's own camera reads it."""
    places = ",".join(quote(a, safe = ":/.[]") for a in addresses)
    return f"bleep://link?c={code}&a={places}&n={quote(name[:40], safe = '')}"


def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")
