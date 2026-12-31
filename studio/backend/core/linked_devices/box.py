# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The sealed line between a linked device and this computer.

Every request a device sends is one HTTP POST whose body only the two ends can read, so neither the
Wi-Fi it crosses nor a tunnel that carries it sees an address, a header or a word of it.

    ask     = b"BLP1" | device id (8) | salt (16) | frames
    answer  = salt (16) | frames
    frame   = length (4, big endian) | AES-256-GCM(kind (1) | data)

Each side of each request has its own key, HKDF-SHA256 of the device's 32-byte key with the salts
above, and counts its frames in the nonce. A cut-off body is noticed: the last frame says END.
"""

from __future__ import annotations

import os
import struct
import zlib
from typing import Iterator, Optional

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

MAGIC = b"BLP1"
ID_BYTES = 8
SALT_BYTES = 16
KEY_BYTES = 32
HEADER_BYTES = len(MAGIC) + ID_BYTES + SALT_BYTES

HEAD = 0
DATA = 1
END = 2
PACKED = 3

FRAME_BYTES = 64 * 1024
_MAX_SEALED_BYTES = FRAME_BYTES + 1 + 16
_PACK_FROM_BYTES = 512

# The app's first name. Another one here, or in the other salts, would cut off every device linked so far.
_ASK = b"bleep device line 1: ask"
_ANSWER = b"bleep device line 1: answer"


class BoxError(ValueError):
    """The bytes are not a sealed message for this key, or were changed or cut off on the way."""


def new_key() -> bytes:
    return os.urandom(KEY_BYTES)


def new_salt() -> bytes:
    return os.urandom(SALT_BYTES)


def derive(key: bytes, salt: bytes, purpose: bytes, length: int = KEY_BYTES) -> bytes:
    return HKDF(algorithm = hashes.SHA256(), length = length, salt = salt, info = purpose).derive(key)


def ask_key(key: bytes, ask_salt: bytes) -> bytes:
    return derive(key, ask_salt, _ASK)


def answer_key(key: bytes, ask_salt: bytes, answer_salt: bytes) -> bytes:
    return derive(key, ask_salt + answer_salt, _ANSWER)


def _nonce(count: int) -> bytes:
    return struct.pack(">IQ", 0, count)


class Sealer:
    def __init__(self, key: bytes) -> None:
        self._aead = AESGCM(key)
        self._count = 0

    def frame(self, kind: int, data: bytes = b"") -> bytes:
        sealed = self._aead.encrypt(_nonce(self._count), bytes((kind,)) + data, None)
        self._count += 1
        return struct.pack(">I", len(sealed)) + sealed

    def data(self, data: bytes, pack: bool = False) -> bytes:
        """``data`` as one or more frames; ``pack`` shrinks the ones that get smaller for it."""
        out = []
        for start in range(0, len(data), FRAME_BYTES):
            piece = data[start : start + FRAME_BYTES]
            if pack and len(piece) >= _PACK_FROM_BYTES:
                packer = zlib.compressobj(6, zlib.DEFLATED, -15)
                packed = packer.compress(piece) + packer.flush()
                if len(packed) < len(piece):
                    out.append(self.frame(PACKED, packed))
                    continue
            out.append(self.frame(DATA, piece))
        return b"".join(out)


class Opener:
    """Feed it bytes as they arrive; it hands back whole frames in order and nothing after END."""

    def __init__(self, key: bytes) -> None:
        self._aead = AESGCM(key)
        self._count = 0
        self._held = bytearray()
        self.ended = False

    def feed(self, data: bytes) -> Iterator[tuple[int, bytes]]:
        self._held += data
        while True:
            frame = self._next()
            if frame is None:
                return
            yield frame

    def _next(self) -> Optional[tuple[int, bytes]]:
        if self.ended:
            if self._held:
                raise BoxError("bytes after the end")
            return None
        if len(self._held) < 4:
            return None
        size = struct.unpack_from(">I", self._held)[0]
        if not 17 <= size <= _MAX_SEALED_BYTES:
            raise BoxError("bad frame size")
        if len(self._held) < 4 + size:
            return None
        sealed = bytes(self._held[4 : 4 + size])
        del self._held[: 4 + size]
        try:
            opened = self._aead.decrypt(_nonce(self._count), sealed, None)
        except InvalidTag:
            raise BoxError("not sealed for this key") from None
        self._count += 1
        kind, data = opened[0], opened[1:]
        if kind == PACKED:
            return DATA, _unpacked(data)
        if kind == END:
            self.ended = True
        elif kind not in (HEAD, DATA):
            raise BoxError("unknown frame")
        return kind, data


def _unpacked(data: bytes) -> bytes:
    opener = zlib.decompressobj(-15)
    try:
        opened = opener.decompress(data, FRAME_BYTES)
    except zlib.error:
        raise BoxError("bad packed frame") from None
    if opener.unconsumed_tail or not opener.eof:
        raise BoxError("bad packed frame")
    return opened


def ask_header(device_id: bytes, salt: bytes) -> bytes:
    return MAGIC + device_id + salt


def read_ask_header(data: bytes) -> tuple[bytes, bytes]:
    if len(data) < HEADER_BYTES or data[: len(MAGIC)] != MAGIC:
        raise BoxError("not a sealed request")
    start = len(MAGIC)
    return bytes(data[start : start + ID_BYTES]), bytes(data[start + ID_BYTES : HEADER_BYTES])
