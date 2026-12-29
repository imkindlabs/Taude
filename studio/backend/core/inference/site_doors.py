# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The outside of the doorman (doorman.py): a website served inside the Windows folder lock gets an
address on this computer that every browser here can open.

Windows keeps the port itself for the locked command, on the address it chose. "localhost" is two
addresses though, 127.0.0.1 and ::1, so Bleep answers on the other one and http://localhost:3000 works
as the command says it does. Nobody else on the network can reach it.
"""

from __future__ import annotations

import collections
import ctypes
import logging
import os
import re
import secrets
import socket
import subprocess
import sys
import threading
from ctypes import wintypes
from pathlib import Path

# The rest of this file is asked on every system, where a command serves what: only the doors are Windows' own.
if sys.platform == "win32":
    from .doorman import inside as doorman

logger = logging.getLogger(__name__)

DOORMAN = Path(__file__).resolve().parent / "doorman" / "inside.py"
_doors: "set[Door]" = set()

# A command that is not marked as a background one but reads like a server. A wrong guess costs 50 ms.
_SERVES = re.compile(
    r"(?<![/\\])\b(server?|serving|runserver|serve_forever|dev|start|preview|watch|listen|flask|uvicorn|"
    r"gunicorn|hypercorn|streamlit|gradio|jupyter|vite|hugo|jekyll)\b|\bphp\s+-S\b|\bapp\.run\b|\.launch\(",
    re.IGNORECASE,
)


def reads_like_a_server(source: str) -> bool:
    return bool(_SERVES.search(source))


def address(port: int) -> tuple[str, int] | None:
    """Where this computer reaches what a locked command serves on [port]."""
    return next((found for door in list(_doors) if (found := door.address(port))), None)
_LOOK_EVERY_S = 1.0
_VISIT_S = 5.0
_LONGEST_SETTING = 32_000  # Windows takes 32767 characters in one
# This account in full, and programs in a lock (app containers run at low integrity): reading and writing.
_WHO = "D:P(A;;GA;;;OW)(A;;GRGW;;;AC)(A;;GRGW;;;S-1-15-2-2)S:(ML;;NW;;;LW)"


class _Attributes(ctypes.Structure):
    _fields_ = [("size", wintypes.DWORD), ("who", ctypes.c_void_p), ("inherit", wintypes.BOOL)]


def _attributes() -> _Attributes:
    who = ctypes.c_void_p()
    if not ctypes.WinDLL("advapi32", use_last_error = True).ConvertStringSecurityDescriptorToSecurityDescriptorW(
        _WHO, 1, ctypes.byref(who), None
    ):
        raise ctypes.WinError(ctypes.get_last_error())
    return _Attributes(ctypes.sizeof(_Attributes), who, False)


class Door:
    """One locked command that may be visited, for as long as it runs."""

    INSIDE = DOORMAN.parent  # the lock has to let the doorman read its own folder

    def __init__(self) -> None:
        self._name = rf"\\.\pipe\bleep-door-{secrets.token_hex(16)}"
        self._word = secrets.token_hex(16)
        self._attributes = _attributes()
        self._changed = threading.Condition()
        self._waiting: collections.deque[doorman.Pipe] = collections.deque()
        self._next: doorman.Pipe | None = None
        self._pid = 0
        self._sites: dict[int, "_Listener"] = {}
        self._closed = threading.Event()
        self._next = self._instance(first = True)
        _doors.add(self)
        threading.Thread(target = self._welcome, daemon = True, name = "door").start()

    # How the command is started

    def wrap(self, command_line: str, env: dict[str, str]) -> str:
        """The line that starts the doorman, which then starts [command_line] itself."""
        settings = f"{self._name}\n{self._word}\n{command_line}"
        if len(settings) > _LONGEST_SETTING:
            return command_line
        env[doorman.SETTINGS] = settings
        python = os.path.join(os.path.realpath(sys.base_prefix), "python.exe")
        return subprocess.list2cmdline([python, "-I", "-S", str(DOORMAN)])

    # The pipe

    def _instance(self, *, first: bool = False) -> doorman.Pipe:
        import _winapi

        first_only = 0x00080000 if first else 0
        return doorman.Pipe(
            _winapi.CreateNamedPipe(
                self._name,
                _winapi.PIPE_ACCESS_DUPLEX | 0x40000000 | first_only,
                0x8,  # bytes, waiting, and never from another computer
                _winapi.PIPE_UNLIMITED_INSTANCES,
                doorman.CHUNK,
                doorman.CHUNK,
                0,
                ctypes.addressof(self._attributes),
            )
        )

    def _welcome(self) -> None:
        while not self._closed.is_set():
            pipe = self._next
            try:
                pipe.accept()
                self._next = self._instance()
            except OSError:
                break
            threading.Thread(target = self._check, args = (pipe,), daemon = True).start()
        doorman.shut(self._next)

    def _check(self, pipe: doorman.Pipe) -> None:
        try:
            if not secrets.compare_digest(doorman.exactly(pipe, len(self._word)), self._word.encode()):
                raise OSError("a stranger at the door")
            pid = pipe.other_end()
        except OSError:
            return doorman.shut(pipe)
        with self._changed:
            if self._closed.is_set():
                return doorman.shut(pipe)
            self._waiting.append(pipe)
            began, self._pid = not self._pid, pid
            self._changed.notify_all()
        if began:
            self._look()

    def visit(self, port: int) -> doorman.Pipe | None:
        """A connection to the website on [port], or None when nobody answers there."""
        with self._changed:
            if not self._changed.wait_for(lambda: self._waiting or self._closed.is_set(), _VISIT_S):
                return None
            if self._closed.is_set():
                return None
            pipe = self._waiting.popleft()
        try:
            pipe.sendall(port.to_bytes(2, "big"))
            if doorman.exactly(pipe, 1) == b"y":
                return pipe
        except OSError:
            pass
        return doorman.shut(pipe)

    # The websites

    def _look(self) -> None:
        """Gives every port that is opened inside its address outside, and takes it away again."""
        before = None
        while not self._closed.wait(_LOOK_EVERY_S):
            try:
                now = listening()
                if now == before:
                    continue
                before, found = now, ports_of(self._pid, now)
            except Exception:  # noqa: BLE001 - a list that could not be read is read again
                logger.debug("could not look for websites", exc_info = True)
                continue
            for port in [port for port in self._sites if port not in found]:
                self._sites.pop(port).close()
            for port in found:
                if port not in self._sites:
                    try:
                        self._sites[port] = _Listener(self, port, found[port])
                    except OSError as problem:
                        logger.info("The website on port %s gets no address here: %s", port, problem)

    def address(self, port: int) -> tuple[str, int] | None:
        site = self._sites.get(port)
        return site.address if site else None

    def close(self) -> None:
        with self._changed:
            if self._closed.is_set():
                return
            self._closed.set()
            _doors.discard(self)
            waiting, self._waiting = list(self._waiting), collections.deque()
            self._changed.notify_all()
        for one in (*waiting, self._next, *self._sites.values()):
            if one is not None:
                doorman.shut(one)
        self._sites = {}


class _Listener:
    def __init__(self, door: Door, port: int, inside: set[str]) -> None:
        self._door = door
        self._port = port
        self._open: set[object] = set()
        self._socket = self._listen(port, inside)
        self.address = self._socket.getsockname()[:2]
        threading.Thread(target = self._serve, daemon = True, name = f"site-{port}").start()

    @staticmethod
    def _listen(port: int, inside: set[str]) -> socket.socket:
        six = (socket.AF_INET6, "::1")
        four = (socket.AF_INET, "127.0.0.1")
        first = four if inside == {"::1"} else six
        for family, host, wanted in ((*first, port), (*four, 0)):
            sock = socket.socket(family, socket.SOCK_STREAM)
            try:
                sock.bind((host, wanted))
                sock.listen(64)
                return sock
            except OSError:
                sock.close()
        raise OSError("no address left on this computer")

    def _serve(self) -> None:
        while True:
            try:
                visitor, _ = self._socket.accept()
            except OSError:
                return
            threading.Thread(target = self._show, args = (visitor,), daemon = True).start()

    def _show(self, visitor: socket.socket) -> None:
        site = self._door.visit(self._port)
        if site is None:
            return doorman.shut(visitor)
        visitor.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self._open.add(visitor)
        try:
            doorman.carry(visitor, site)
        finally:
            self._open.discard(visitor)

    def close(self) -> None:
        doorman.shut(self._socket)
        for visitor in list(self._open):
            doorman.shut(visitor)


def listening() -> frozenset[tuple[int, str, int]]:
    """Every program that waits for visitors on this computer: port, address, process."""
    import psutil

    return frozenset(
        (row.laddr.port, row.laddr.ip, row.pid)
        for row in psutil.net_connections("tcp")
        if row.status == psutil.CONN_LISTEN and row.pid
    )


def ports_of(pid: int, rows: frozenset[tuple[int, str, int]]) -> dict[int, set[str]]:
    """The ports that [pid] and everything it started listen on, each with its addresses."""
    import psutil

    try:
        family = {pid, *(one.pid for one in psutil.Process(pid).children(recursive = True))}
    except psutil.Error:
        return {}
    found: dict[int, set[str]] = {}
    for port, host, owner in rows:
        if owner in family:
            found.setdefault(port, set()).add(host)
    return found
