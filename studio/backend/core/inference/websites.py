# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The websites that are being built on this computer: what a chat's own commands serve, and what a
person started from a project's folder. Nothing else that listens here is ever looked at."""

from __future__ import annotations

import concurrent.futures
import html
import os
import re
import socket
import threading
import time
from dataclasses import dataclass

from . import site_doors

_ASK_S = 1.5
_ASKED_AGAIN_S = 20.0
_FRESH_S = 2.0
_HEAD_BYTES = 64 * 1024
_TITLE = re.compile(rb"<title[^>]*>(.*?)</title", re.IGNORECASE | re.DOTALL)
_CHARSET = re.compile(rb"charset=[\"']?([\w-]+)", re.IGNORECASE)


@dataclass(frozen = True)
class Website:
    port: int
    address: tuple[str, int]
    # False for what answers but is no page to look at: the server behind a site, a live-reload line.
    page: bool = False
    title: str = ""
    thread: str | None = None
    project: str | None = None


def of_process(pid: int | None) -> list[int]:
    """The ports that a command serves on right now."""
    return sorted(site_doors.ports_of(pid, site_doors.listening())) if pid else []


def address_of(port: int, hosts: set[str]) -> tuple[str, int]:
    """Where this computer opens it. What a lock hides has a door on another address."""
    if door := site_doors.address(port):
        return door
    if hosts & {"127.0.0.1", "0.0.0.0"}:
        return "127.0.0.1", port
    if hosts & {"::1", "::"}:
        return "::1", port
    return next(iter(sorted(hosts)), "127.0.0.1"), port


_lock = threading.Lock()
_known: tuple[float, str, list[Website]] = (0.0, "", [])
_asked: dict[tuple[int, int], tuple[float, tuple[bool, str] | None]] = {}


def current(*, fresh: bool = False) -> list[Website]:
    """Every website there is now, newest command first. Asked twice at once it looks only once."""
    global _known
    from .tool_tasks import _account_id

    account = _account_id()
    with _lock:
        at, whose, found = _known
        if fresh or whose != account or time.monotonic() - at > _FRESH_S:
            found = _find()
            _known = (time.monotonic(), account, found)
        return found


def on_port(port: int) -> Website | None:
    """The website on [port], if it is one of ours. A port that just opened is looked for again."""
    for fresh in (False, True):
        if found := next((site for site in current(fresh = fresh) if site.port == port), None):
            return found
    return None


def _find() -> list[Website]:
    from . import tool_tasks

    rows = site_doors.listening()
    hosts: dict[int, set[str]] = {}
    owners: dict[int, int] = {}
    for port, host, pid in rows:
        hosts.setdefault(port, set()).add(host)
        owners[port] = pid
    found: dict[int, dict] = {}
    for task in reversed(tool_tasks.running_tasks()):
        for port in site_doors.ports_of(task.pid, rows) if task.pid else ():
            found.setdefault(port, {"thread": task.thread_id})
    folders = _project_folders()
    ours = _own_processes() if folders else set()
    for port, pid in owners.items():
        if port not in found and pid not in ours and (project := _project_of(pid, folders)):
            found[port] = {"project": project}
    if not found:
        return []
    places = {port: address_of(port, hosts[port]) for port in found}
    with concurrent.futures.ThreadPoolExecutor(min(8, len(found))) as asking:
        answers = dict(
            zip(found, asking.map(lambda port: _ask(owners[port], port, places[port]), found))
        )
    return [
        Website(port, places[port], page = answers[port][0], title = answers[port][1], **whose)
        for port, whose in found.items()
        if answers[port] is not None
    ]


def _project_folders() -> list[tuple[str, str]]:
    from storage.studio_db import available_project_working_folder, list_chat_projects

    folders = []
    for project in list_chat_projects():
        if path := available_project_working_folder(project):
            folders.append((os.path.normcase(os.path.realpath(path)), project["id"]))
    # The innermost folder says whose it is.
    return sorted(folders, key = lambda one: -len(one[0]))


def _project_of(pid: int, folders: list[tuple[str, str]]) -> str | None:
    import psutil

    try:
        place = os.path.normcase(os.path.realpath(psutil.Process(pid).cwd()))
    except (psutil.Error, OSError):
        return None
    return next((who for path, who in folders if place == path or place.startswith(path + os.sep)), None)


def _own_processes() -> set[int]:
    """Taude itself and what it runs for itself: they may have been started from a project's folder too."""
    import psutil

    me = psutil.Process()
    try:
        return {me.pid, *(one.pid for one in (*me.parents(), *me.children(recursive = True)))}
    except psutil.Error:
        return {me.pid}


def _ask(pid: int, port: int, address: tuple[str, int]) -> tuple[bool, str] | None:
    """Whether it speaks HTTP, whether that is a page, and the page's title. Remembered for a while."""
    now = time.monotonic()
    at, answer = _asked.get((pid, port), (-_ASKED_AGAIN_S, None))
    if answer is not None and now - at < _ASKED_AGAIN_S:
        return answer
    answer = _first_answer(port, address)
    if len(_asked) > 200:
        _asked.clear()
    _asked[pid, port] = (now, answer)
    return answer


def _first_answer(port: int, address: tuple[str, int]) -> tuple[bool, str] | None:
    data = b""
    ends = time.monotonic() + _ASK_S
    try:
        with socket.create_connection(address, _ASK_S) as sock:
            sock.sendall(
                f"GET / HTTP/1.1\r\nHost: localhost:{port}\r\nAccept: text/html,*/*;q=0.8\r\n"
                "User-Agent: Taude\r\nConnection: close\r\n\r\n".encode()
            )
            while len(data) < _HEAD_BYTES and not _TITLE.search(data):
                if (left := ends - time.monotonic()) <= 0:
                    break
                sock.settimeout(left)
                more = sock.recv(16 * 1024)
                if not more:
                    break
                data += more
    except OSError:
        pass
    return read_answer(data)


def read_answer(data: bytes) -> tuple[bool, str] | None:
    if not data.startswith(b"HTTP/"):
        return None
    head = data.partition(b"\r\n\r\n")[0].lower()
    # A page that moves on ("/" to "/login") is one; the browser follows it.
    page = b"text/html" in head or bool(re.match(rb"http/\S+ 30\d", head))
    title = _TITLE.search(data)
    if not title:
        return page, ""
    charset = _CHARSET.search(data)
    try:
        text = title[1].decode(charset[1].decode() if charset else "utf-8", "replace")
    except LookupError:
        text = title[1].decode("utf-8", "replace")
    return page, " ".join(html.unescape(text).split())[:120]
