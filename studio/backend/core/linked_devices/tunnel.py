# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The way in from anywhere, kept open for as long as it is wanted.

A laptop sleeps, changes networks and starts before its Wi-Fi does, so one try is not enough: when the
tunnel does not open or stops working, it is opened again, sooner at first and then less often. Its
address counts only once Cloudflare hands requests on to this computer. A phone that asks for the name
earlier would remember for a while that there is none."""

from __future__ import annotations

import http.client
import socket
import ssl
import threading
import time
from typing import Any, Callable, Optional
from urllib.parse import urlsplit

from loggers import get_logger

logger = get_logger(__name__)

_READY_SECONDS = 60.0
_REACHED_SECONDS = 75.0
_REACH_AGAIN_SECONDS = 2.0
_LOOK_SECONDS = 60.0
_ASK_SECONDS = 300.0
_ASK_AGAIN_SECONDS = 15.0
_SLEPT_SECONDS = 30.0
_PAUSES = (3.0, 10.0, 30.0, 60.0, 120.0, 300.0)
_BUSY_SECONDS = 900.0
_HELD_SECONDS = 120.0


class NoTunnel(Exception):
    """Why it did not open, as a code for the page."""


def answers(url: str, path: str, timeout: float = 6.0) -> Optional[bool]:
    """Whether Cloudflare hands a request for ``url`` on to the gate, whose answer to a stranger is an
    empty 404. None when Cloudflare itself cannot be reached, which says nothing about the tunnel."""
    from cloudflare_tunnel import _edge_addresses

    host = urlsplit(url).hostname or ""
    ask = (
        f"POST {path} HTTP/1.1\r\nHost: {host}\r\nUser-Agent: bleep\r\n"
        "Content-Length: 0\r\nConnection: close\r\n\r\n"
    ).encode()
    for address in _edge_addresses():
        try:
            with socket.create_connection((address, 443), timeout = timeout) as raw:
                with ssl.create_default_context().wrap_socket(raw, server_hostname = host) as line:
                    line.sendall(ask)
                    response = http.client.HTTPResponse(line, method = "POST")
                    response.begin()
        except (OSError, http.client.HTTPException):
            continue
        return response.status == 404
    return None


class Keeper:
    """One wanted tunnel. ``port`` opens the gate it leads to and says where; ``moved`` hears every new
    address, and None when there is none any more."""

    def __init__(self, port: Callable[[], int], path: str, moved: Callable[[Optional[str]], None]) -> None:
        self._port = port
        self._path = path
        self._moved = moved
        self._lock = threading.Lock()
        self._ended = threading.Event()
        self._stirred = threading.Event()
        self._fallen: Any = None
        self._tunnel: Any = None
        self._thread: Optional[threading.Thread] = None
        self.url: Optional[str] = None
        self.error: Optional[str] = None
        self.fetching = False

    def start(self) -> None:
        self._thread = threading.Thread(target = self._keep, name = "linked-devices-tunnel", daemon = True)
        self._thread.start()

    def stop(self) -> None:
        self._ended.set()
        self._stirred.set()
        with self._lock:
            tunnel, self._tunnel, self.url = self._tunnel, None, None
        if tunnel is not None:
            tunnel.stop()

    def look(self) -> None:
        """Something changed, such as the network: look now instead of at the next turn."""
        self._stirred.set()

    @property
    def state(self) -> str:
        return "on" if self.url else "starting"

    # --- The thread ------------------------------------------------------------------------------

    def _keep(self) -> None:
        failed = 0
        while not self._ended.is_set():
            opened_at = time.monotonic()
            try:
                # A network that blocks the usual way (QUIC) mostly lets the older one through.
                tunnel = self._open("http2" if failed % 2 else None)
            except NoTunnel as problem:
                code = str(problem)
                failed += 1
            except Exception:  # noqa: BLE001 - tried again below, and shown on the page
                logger.warning("Linked devices: the tunnel did not open", exc_info = True)
                code = "tunnel_failed"
                failed += 1
            else:
                self._watch(tunnel)
                self._drop(tunnel)
                if self._ended.is_set():
                    return
                code = "tunnel_lost"
                # One that keeps falling over is opened less and less often too.
                failed = 1 if time.monotonic() - opened_at > _HELD_SECONDS else failed + 1
            if self._ended.is_set():
                return
            pause = _BUSY_SECONDS if code == "tunnel_busy" else _PAUSES[min(failed, len(_PAUSES)) - 1]
            self.error = code
            logger.warning("Linked devices: no tunnel (%s), next try in %.0f s", code, pause)
            self._rest(pause)

    def _rest(self, seconds: float) -> None:
        """A pause that ends early when the computer wakes up or changes networks."""
        self._stirred.clear()
        until = time.monotonic() + seconds
        while not self._ended.is_set() and (left := until - time.monotonic()) > 0:
            before = time.time()
            step = min(left, _LOOK_SECONDS)
            if self._stirred.wait(step) or time.time() - before > step + _SLEPT_SECONDS:
                return

    def _fell(self, tunnel: Any) -> None:
        self._fallen = tunnel
        self._stirred.set()

    def _of_use(self, tunnel: Any) -> bool:
        return not self._ended.is_set() and self._fallen is not tunnel and tunnel.is_running()

    def _open(self, protocol: Optional[str]) -> Any:
        from cloudflare_tunnel import _RATE_LIMITED_RE, CloudflareTunnel, ensure_cloudflared, find_cloudflared

        self.fetching = find_cloudflared() is None
        try:
            binary = ensure_cloudflared()
        finally:
            self.fetching = False
        if not binary:
            raise NoTunnel("no_tunnel_program")
        # Only sealed requests get past the gate, so this one does not pause tools as a public
        # address of the whole server does.
        tunnel = CloudflareTunnel(
            self._port(), binary, protocol = protocol, origin_host = "127.0.0.1", opens_server = False
        )
        with self._lock:
            if self._ended.is_set():
                raise NoTunnel("stopped")
            self._tunnel = tunnel
        try:
            tunnel.start()
            url = tunnel.wait_for_ready(_READY_SECONDS)
            if not url:
                said = tunnel.output_tail()
                if self._ended.is_set():
                    raise NoTunnel("stopped")
                logger.warning("Linked devices: cloudflared (%s) did not connect:\n%s", protocol or "auto", said)
                busy = tunnel.url is None and _RATE_LIMITED_RE.search(said)
                raise NoTunnel("tunnel_busy" if busy else "tunnel_failed")
            tunnel.set_on_exit(self._fell)
            self._reach(tunnel, url)
            with self._lock:
                if self._ended.is_set():
                    raise NoTunnel("stopped")
                self.url, self.error = url, None
        except BaseException:
            self._drop(tunnel)
            raise
        logger.info("Linked devices: the tunnel is open")
        self._moved(url)
        return tunnel

    def _reach(self, tunnel: Any, url: str) -> None:
        """Wait until requests come through. It takes Cloudflare up to half a minute to know a new address."""
        from cloudflare_tunnel import _wait_for_dns

        until = time.monotonic() + _REACHED_SECONDS
        while (said := answers(url, self._path)) is False:
            self._stirred.wait(_REACH_AGAIN_SECONDS)
            self._stirred.clear()
            if time.monotonic() > until or not self._of_use(tunnel):
                raise NoTunnel("tunnel_failed")
        if said is None:
            return  # This network keeps us from looking; the connection itself stands.
        _wait_for_dns(urlsplit(url).hostname or "", until)

    def _watch(self, tunnel: Any) -> None:
        """Returns when this tunnel is of no use any more."""
        asked = time.monotonic()
        missed = 0
        while True:
            before = time.time()
            step = _ASK_AGAIN_SECONDS if missed else _LOOK_SECONDS
            stirred = self._stirred.wait(step)
            self._stirred.clear()
            if not self._of_use(tunnel):
                return
            slept = time.time() - before > step + _SLEPT_SECONDS
            if not (stirred or slept or missed or time.monotonic() - asked >= _ASK_SECONDS):
                continue
            asked = time.monotonic()
            said = answers(tunnel.url, self._path)
            # Offline is not the tunnel's fault: it comes back by itself, with the same address.
            missed = missed + 1 if said is False else 0
            if missed >= 3:
                return

    def _drop(self, tunnel: Any) -> None:
        with self._lock:
            had, self.url = self.url, None
            if self._tunnel is tunnel:
                self._tunnel = None
        tunnel.stop()
        if had:
            self._moved(None)
