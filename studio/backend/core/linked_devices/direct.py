# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The direct line from anywhere, made by iroh (https://iroh.computer).

A computer is called by its public key instead of an address, so a device finds it after a restart and in
any network. Both sides meet at a public relay, which only hands sealed bytes on, and change to a line of
their own as soon as their routers let them. Nothing is published: a caller asks every relay for the key.

What goes over it is what goes over Wi-Fi. The computer that is called leads each stream to its gate, and
the calling side has a door on its own loopback that stands for the other computer."""

from __future__ import annotations

import asyncio
import importlib.util
import os
import threading
import time
from typing import Any, Callable, Optional

from loggers import get_logger

logger = get_logger(__name__)

SCHEME = "iroh://"
KEY_KIND = "direct_line"
_OWN = "own"
_ALPN = b"taude/line/1"
_PIECE = 65_536
_LOOK_SECONDS = 12.0
_IDLE_SECONDS = 90.0
_NEW_SECONDS = 5.0
_MOST_CALLERS = 64
_MOST_STREAMS = 64
_PAUSES = (3.0, 10.0, 30.0, 60.0)


def available() -> bool:
    return importlib.util.find_spec("iroh") is not None


def own_key() -> bytes:
    """This computer's key for the line, made once. Its public half is its address."""
    from storage import credential_secrets

    if not (kept := credential_secrets.get_secret(KEY_KIND, _OWN)):
        # One that no longer opens is replaced: devices learn the new address the next time they are here.
        credential_secrets.upsert_secret(KEY_KIND, _OWN, kept := os.urandom(32).hex())
    return bytes.fromhex(kept)


def address_of(key: bytes) -> str:
    import iroh

    return SCHEME + str(iroh.SecretKey.from_bytes(key).public())


async def _bind(**more: Any) -> Any:
    import iroh

    return await iroh.Endpoint.bind(
        iroh.EndpointOptions(preset = iroh.preset_minimal(), relay_mode = iroh.RelayMode.default_mode(), **more)
    )


def _places(address: str) -> list:
    """Where to ask for it: it waits at whichever relay is nearest to it, and only there."""
    import iroh

    key = iroh.EndpointId.from_string(address.removeprefix(SCHEME))
    return [iroh.EndpointAddr(key, relay, []) for relay in iroh.RelayMode.default_mode().relay_map().urls()]


async def _there(reader: asyncio.StreamReader, send: Any) -> None:
    while data := await reader.read(_PIECE):
        await send.write_all(data)
    await send.finish()


async def _back(recv: Any, writer: asyncio.StreamWriter) -> None:
    while data := await recv.read(_PIECE):
        writer.write(data)
        await writer.drain()
    writer.write_eof()


async def _join(stream: Any, reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
    """Hands both directions on until both ended, or until one broke: then the other side must hear of it."""
    send, recv = stream.send(), stream.recv()
    ways = [asyncio.ensure_future(_there(reader, send)), asyncio.ensure_future(_back(recv, writer))]
    try:
        await asyncio.gather(*ways)
    except Exception:  # noqa: BLE001 - either end may be gone at any time, which is how most lines end
        for end in (lambda: send.reset(0), lambda: recv.stop(0)):
            try:
                await end()
            except Exception:  # noqa: BLE001
                pass
    finally:
        for way in ways:
            way.cancel()
        writer.close()


class Host:
    """Lets callers in for as long as it is wanted and leads them to ``port()`` on this computer's loopback."""

    def __init__(self, key: bytes, port: Callable[[], int]) -> None:
        self.address = address_of(key)
        self._key = key
        self._port = port
        self._loop: Optional[asyncio.AbstractEventLoop] = None
        self._task: Optional[asyncio.Task] = None
        self._end: Any = None
        self._stopped = False
        self._thread = threading.Thread(target = self._run, name = "direct-line", daemon = True)

    @property
    def online(self) -> bool:
        """Whether it waits at a relay, where callers find it."""
        end = self._end
        return end is not None and any(relay.is_connected for relay in end.home_relay_status())

    def start(self) -> None:
        self._thread.start()

    def stop(self) -> None:
        self._stopped = True
        loop, task = self._loop, self._task
        if loop is not None and task is not None:
            try:
                loop.call_soon_threadsafe(task.cancel)
            except RuntimeError:  # it ended by itself
                return
        self._thread.join(5)

    def _run(self) -> None:
        try:
            asyncio.run(self._keep())
        except asyncio.CancelledError:
            pass

    async def _keep(self) -> None:
        self._loop, self._task = asyncio.get_running_loop(), asyncio.current_task()
        failed = 0
        while not self._stopped:
            began = time.monotonic()
            try:
                await self._serve(await asyncio.to_thread(self._port))
            except Exception as exc:  # noqa: BLE001 - tries again
                logger.warning("Direct line: %s", exc or type(exc).__name__)
            failed = 0 if time.monotonic() - began > 300 else failed
            await asyncio.sleep(_PAUSES[min(failed, len(_PAUSES) - 1)])
            failed += 1

    async def _serve(self, port: int) -> None:
        end = self._end = await _bind(secret_key = self._key, alpns = [_ALPN])
        callers: set[asyncio.Task] = set()
        try:
            while (caller := await end.accept_next()) is not None:
                if len(callers) >= _MOST_CALLERS:
                    await caller.refuse()
                    continue
                task = asyncio.ensure_future(self._caller(caller, port))
                callers.add(task)
                task.add_done_callback(callers.discard)
        finally:
            self._end = None
            for task in callers:
                task.cancel()
            await asyncio.shield(end.close())

    async def _caller(self, caller: Any, port: int) -> None:
        streams: set[asyncio.Task] = set()
        try:
            async with asyncio.timeout(_LOOK_SECONDS):
                line = await (await caller.accept()).connect()
            line.set_max_concurrent_bi_streams(_MOST_STREAMS)
            while True:
                stream = await line.accept_bi()
                task = asyncio.ensure_future(self._stream(stream, port))
                streams.add(task)
                task.add_done_callback(streams.discard)
        except Exception as exc:  # noqa: BLE001 - the caller left
            logger.debug("Direct line: a caller left (%s)", exc or type(exc).__name__)
        finally:
            for task in streams:
                task.cancel()

    async def _stream(self, stream: Any, port: int) -> None:
        try:
            reader, writer = await asyncio.open_connection("127.0.0.1", port)
        except OSError:
            await stream.send().reset(0)
            return
        await _join(stream, reader, writer)


class Door:
    """Another computer, as an address on this one's loopback. It calls when the door is used."""

    def __init__(self, address: str) -> None:
        self.address = address
        self.url = ""
        self._server: Optional[asyncio.Server] = None
        self._end: Any = None
        self._line: Any = None
        self._since = 0.0
        self._calling = asyncio.Lock()
        self._open = 0
        self._left: Optional[asyncio.TimerHandle] = None

    async def start(self) -> None:
        self._server = await asyncio.start_server(self._enter, "127.0.0.1", 0)
        self.url = f"http://127.0.0.1:{self._server.sockets[0].getsockname()[1]}"

    async def call(self, *, again: bool = False) -> Any:
        """The line to it, made when there is none. ``again`` makes a new one unless it was made just now."""
        async with self._calling:
            old = again and time.monotonic() - self._since > _NEW_SECONDS
            if self._line is not None and self._line.close_reason() is None and not old:
                return self._line
            self._line = None
            if self._end is None or self._end.is_closed():
                self._end = await _bind()
            self._line = await self._look(self._end)
            self._since = time.monotonic()
            self._rest()
            return self._line

    async def _look(self, end: Any) -> Any:
        from iroh import IrohError

        calls = [asyncio.ensure_future(end.connect(place, _ALPN)) for place in _places(self.address)]
        problem = None
        try:
            async with asyncio.timeout(_LOOK_SECONDS):
                for call in asyncio.as_completed(calls):
                    try:
                        return await call
                    except IrohError as exc:
                        problem = exc
            raise ConnectionError("not reached") from problem
        finally:
            for call in calls:
                call.cancel()

    async def _enter(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
        self._open += 1
        try:
            stream = await (await self.call()).open_bi()
        except Exception:  # noqa: BLE001 - whoever came in sees a closed door
            writer.close()
        else:
            await _join(stream, reader, writer)
        finally:
            self._open -= 1
            self._rest()

    def _rest(self) -> None:
        """Hangs up when the door was not used for a while."""
        if self._left is not None:
            self._left.cancel()
        self._left = None
        if self._open == 0 and self._end is not None:
            self._left = asyncio.get_running_loop().call_later(
                _IDLE_SECONDS, lambda: asyncio.ensure_future(self._hang_up())
            )

    async def _hang_up(self) -> None:
        async with self._calling:
            if self._open:
                return
            end, self._end, self._line = self._end, None, None
            if end is not None:
                await end.close()

    async def close(self) -> None:
        if self._server is not None:
            self._server.close()
        self._open = 0
        await self._hang_up()


_doors: dict[str, Door] = {}


async def door(address: str) -> str:
    """The loopback address that stands for ``address``, once somebody answers there."""
    if not available():
        raise ConnectionError("no direct line here")
    found = _doors.get(address)
    if found is None:
        found = _doors[address] = Door(address)
        await found.start()
    # Somebody asks where it is because the way they had stopped working, and a line that was cut without a word
    # still looks open for half a minute.
    await found.call(again = True)
    return found.url
