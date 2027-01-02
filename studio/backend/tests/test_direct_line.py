# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The direct line, with both ends on this computer and no relay."""

import asyncio
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import httpx
import pytest

iroh = pytest.importorskip("iroh")

from core.linked_devices import direct  # noqa: E402

KEY = bytes(range(32))
BIG = 3_000_000


class _Gate(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_args):
        pass

    def do_POST(self):
        asked = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if self.path == "/slow":
            self.send_response(200)
            self.send_header("Connection", "close")
            self.end_headers()
            try:
                for _ in range(200):
                    self.wfile.write(b"beat\n")
                    self.wfile.flush()
                    time.sleep(0.02)
            except OSError:
                self.server.left.set()
            return
        body = asked[::-1] if self.path == "/turn" else b"x" * BIG
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


@pytest.fixture
def gate():
    server = ThreadingHTTPServer(("127.0.0.1", 0), _Gate)
    server.left = threading.Event()
    threading.Thread(target = server.serve_forever, daemon = True).start()
    yield server
    server.shutdown()
    server.server_close()


@pytest.fixture
def near(monkeypatch):
    """No relay: the caller is told the sockets of the one that waits."""
    ends = {}

    async def bind(**more):
        end = await iroh.Endpoint.bind(
            iroh.EndpointOptions(preset = iroh.preset_minimal(), relay_mode = iroh.RelayMode.disabled(), **more)
        )
        if more.get("alpns"):
            ends[direct.SCHEME + str(end.id())] = end.addr()
        return end

    monkeypatch.setattr(direct, "_bind", bind)
    monkeypatch.setattr(direct, "_places", lambda address: [ends[address]])
    monkeypatch.setattr(direct, "_LOOK_SECONDS", 3.0)
    monkeypatch.setattr(direct, "_doors", {})
    return ends


def _host(gate, near):
    host = direct.Host(KEY, lambda: gate.server_address[1])
    near.pop(host.address, None)
    host.start()
    for _ in range(200):
        if host.address in near:
            return host
        time.sleep(0.02)
    raise AssertionError("the host does not wait")


def test_the_address_stays_the_same():
    assert direct.address_of(KEY) == direct.address_of(KEY)
    assert direct.address_of(KEY).startswith("iroh://")
    assert len(direct.address_of(KEY)) == len("iroh://") + 64


def test_what_is_asked_and_answered_arrives_whole(gate, near):
    host = _host(gate, near)

    async def run():
        url = await direct.door(host.address)
        assert url.startswith("http://127.0.0.1:")
        assert await direct.door(host.address) == url
        async with httpx.AsyncClient() as web:
            words = bytes(range(256)) * 4000
            assert (await web.post(f"{url}/turn", content = words)).content == words[::-1]
            several = await asyncio.gather(*(web.post(f"{url}/big") for _ in range(12)))
            assert [len(one.content) for one in several] == [BIG] * 12
        await direct._doors[host.address].close()

    try:
        asyncio.run(run())
    finally:
        host.stop()


def test_a_caller_that_leaves_ends_what_was_answered(gate, near):
    host = _host(gate, near)

    async def run():
        url = await direct.door(host.address)
        async with httpx.AsyncClient() as web, web.stream("POST", f"{url}/slow") as answer:
            async for _ in answer.aiter_bytes():
                break
        assert await asyncio.to_thread(gate.left.wait, 5)
        await direct._doors[host.address].close()

    try:
        asyncio.run(run())
    finally:
        host.stop()


def test_it_calls_again_after_the_other_one_was_away(gate, near):
    host = _host(gate, near)

    async def run():
        url = await direct.door(host.address)
        async with httpx.AsyncClient() as web:
            await web.post(f"{url}/turn", content = b"one")
        await asyncio.to_thread(host.stop)
        with pytest.raises((httpx.HTTPError, ConnectionError, TimeoutError)):
            await direct._doors[host.address]._hang_up()
            await direct.door(host.address)
        second = await asyncio.to_thread(_host, gate, near)
        try:
            assert await direct.door(host.address) == url
            async with httpx.AsyncClient() as web:
                assert (await web.post(f"{url}/turn", content = b"two")).content == b"owt"
            await direct._doors[host.address].close()
        finally:
            await asyncio.to_thread(second.stop)

    try:
        asyncio.run(run())
    finally:
        host.stop()


def test_it_hangs_up_when_nobody_uses_it(gate, near, monkeypatch):
    monkeypatch.setattr(direct, "_IDLE_SECONDS", 0.2)
    host = _host(gate, near)

    async def run():
        url = await direct.door(host.address)
        door = direct._doors[host.address]
        for _ in range(100):
            if door._end is None:
                break
            await asyncio.sleep(0.05)
        assert door._end is None
        # The address still works: using it calls again.
        async with httpx.AsyncClient() as web:
            assert (await web.post(f"{url}/turn", content = b"again")).content == b"niaga"
        await door.close()

    try:
        asyncio.run(run())
    finally:
        host.stop()
