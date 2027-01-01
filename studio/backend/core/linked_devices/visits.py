# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A linked phone looks at a website that is being built on this computer.

The phone's browser opens connections, and each one is carried here over the sealed line as it is, byte
for byte, so live reload and web sockets work too. A visit is one long answer (what the website says)
and a question for everything the browser says after its first words. Only websites that Taude knows can
be visited (core/inference/websites.py), never another port of this computer.
"""

from __future__ import annotations

import asyncio
import logging
import re
import socket
from typing import AsyncIterator

logger = logging.getLogger(__name__)

CHUNK = 64 * 1024
MOST = 96  # at once, for one phone: a page opens six at a time, and live reload keeps some
BEAT_S = 15.0
_ID = re.compile(r"[0-9a-f]{16,32}")


class NoSite(Exception):
    pass


class Visits:
    def __init__(self) -> None:
        self._open: dict[tuple[str, str], asyncio.StreamWriter] = {}

    async def begin(
        self, device: str, visit: str, address: tuple[str, int], first: bytes
    ) -> AsyncIterator[bytes]:
        """Says [first] to the website; what comes back are pieces, each after its length. An empty piece
        only tells that the visit is still going on."""
        key = (device, visit)
        if not _ID.fullmatch(visit) or key in self._open:
            raise NoSite("This connection is already open.")
        if sum(who == device for who, _ in self._open) >= MOST:
            raise NoSite("Too many connections at once.")
        try:
            reader, writer = await asyncio.wait_for(asyncio.open_connection(*address), 5)
        except (OSError, asyncio.TimeoutError) as gone:
            raise NoSite("The website isn't responding.") from gone
        if line := writer.get_extra_info("socket"):
            line.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self._open[key] = writer
        writer.write(first)
        return self._answers(key, reader, writer)

    async def _answers(self, key, reader, writer) -> AsyncIterator[bytes]:
        waiting = None
        try:
            yield _piece(b"")  # it answers: the phone may say more
            while True:
                waiting = waiting or asyncio.ensure_future(reader.read(CHUNK))
                done, _ = await asyncio.wait({waiting}, timeout = BEAT_S)
                if not done:
                    yield _piece(b"")
                    continue
                data, waiting = waiting.result(), None
                if not data:
                    return
                yield _piece(data)
        except OSError:
            return
        finally:
            if waiting is not None:
                waiting.cancel()
            self._open.pop(key, None)
            writer.close()

    async def say(self, device: str, visit: str, data: bytes) -> None:
        """More from the browser. The phone sends the next only after this one is through."""
        writer = self._open.get((device, visit))
        if writer is None or writer.is_closing():
            raise NoSite("This connection has ended.")
        writer.write(data)
        try:
            await writer.drain()
        except OSError as gone:
            raise NoSite("This connection has ended.") from gone


def _piece(data: bytes) -> bytes:
    return len(data).to_bytes(4, "big") + data


visits = Visits()
