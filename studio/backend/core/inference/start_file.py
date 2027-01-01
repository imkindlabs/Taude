# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Starts the model server behind a connection from the start file its owner chose.

A start file is a script the owner already uses to run a server on this computer. It runs outside the sandbox, and
a model may be able to write to the folder it sits in, so it is pinned to the contents it had when it was chosen and
cannot be changed while it runs."""

from __future__ import annotations

import asyncio
import hashlib
import ipaddress
import os
import socket
import subprocess
import sys
import threading
from collections import deque
from dataclasses import dataclass, field
from pathlib import Path
from typing import Optional
from urllib.parse import urlsplit

import httpx
import structlog

logger = structlog.get_logger(__name__)

SETTING_KEY = "connection_start_files"
MAX_BYTES = 1024 * 1024
START_TIMEOUT_S = 600.0
# A script that ends at once may have left its server starting in a window of its own.
AFTER_EXIT_S = 60.0
POLL_S = 0.5
_SUFFIXES = (".bat", ".cmd") if sys.platform == "win32" else (".sh", ".command")
_SHELLS = ("sh", "bash", "zsh")

CHANGED = "The start script has changed since you selected it. If you made the change, select the file again."


class StartFileError(ValueError):
    """A reason the owner can read."""


@dataclass
class _Runner:
    state: str = "stopped"  # stopped, starting, running, failed
    detail: Optional[str] = None
    process: Optional[subprocess.Popen] = None
    held: Optional[int] = None
    output: deque = field(default_factory = lambda: deque(maxlen = 60))
    task: Optional[asyncio.Task] = None


_runners: dict[str, _Runner] = {}


# ── What the owner chose ─────────────────────────────────────────


def _saved() -> dict[str, dict]:
    from storage.studio_db import get_app_setting
    from utils.account_context import OWNER, run_as

    value = run_as(OWNER, get_app_setting, SETTING_KEY, None)
    return value if isinstance(value, dict) else {}


def _save(value: dict[str, dict]) -> None:
    from storage.studio_db import upsert_app_settings
    from utils.account_context import OWNER, run_as

    run_as(OWNER, upsert_app_settings, {SETTING_KEY: value}, read_back = False)


def saved_for(provider_id: str) -> Optional[dict]:
    entry = _saved().get(provider_id)
    return entry if isinstance(entry, dict) and entry.get("path") and entry.get("sha256") else None


def choose(provider_id: str, path: str, *, on_open: bool = True) -> dict:
    """Remember a file the owner picked in the desktop dialog, with the contents it has now."""
    if Path(path).suffix.lower() not in _SUFFIXES:
        raise StartFileError(f"Choose a {' or '.join(_SUFFIXES)} file.")
    if any(c in path for c in '%"\r\n'):
        raise StartFileError("The file's path contains an unsupported character.")
    content, held = _open_pinned(path)
    _release(held)
    if sys.platform != "win32":
        _shell_for(content)
    entry = {"path": path, "sha256": hashlib.sha256(content).hexdigest(), "on_open": bool(on_open)}
    _save({**_saved(), provider_id: entry})
    runner = _runners.get(provider_id)
    if runner is not None and runner.state == "failed":
        _runners.pop(provider_id)
    return entry


def set_on_open(provider_id: str, on_open: bool) -> None:
    entry = saved_for(provider_id)
    if entry is None:
        raise StartFileError("This connection has no start script.")
    _save({**_saved(), provider_id: {**entry, "on_open": bool(on_open)}})


async def forget(provider_id: str) -> None:
    await stop(provider_id)
    _runners.pop(provider_id, None)
    saved = await asyncio.to_thread(_saved)
    if saved.pop(provider_id, None) is not None:
        await asyncio.to_thread(_save, saved)


def status(provider_id: str) -> dict:
    runner = _runners.get(provider_id) or _Runner()
    return {"state": runner.state, "detail": runner.detail}


def statuses() -> dict[str, dict]:
    return {
        provider_id: {
            "path": entry["path"],
            "on_open": entry.get("on_open") is True,
            **status(provider_id),
        }
        for provider_id, entry in _saved().items()
        if isinstance(entry, dict) and entry.get("path")
    }


# ── The file itself ──────────────────────────────────────────────


def _open_pinned(path: str) -> tuple[bytes, Optional[int]]:
    """The contents, and on Windows a handle that keeps everyone else from writing, renaming or deleting the file.
    cmd reads a script line by line as it runs, so checking it only once beforehand would not be enough."""
    descriptor = None
    try:
        if sys.platform == "win32":
            import ctypes
            import msvcrt
            from ctypes import wintypes

            create = ctypes.WinDLL("kernel32", use_last_error = True).CreateFileW
            create.restype = wintypes.HANDLE
            create.argtypes = (
                wintypes.LPCWSTR,
                wintypes.DWORD,
                wintypes.DWORD,
                wintypes.LPVOID,
                wintypes.DWORD,
                wintypes.DWORD,
                wintypes.HANDLE,
            )
            generic_read, share_read, open_existing, open_link_itself = 0x80000000, 1, 3, 0x00200000
            handle = create(path, generic_read, share_read, None, open_existing, open_link_itself, None)
            if handle is None or handle == wintypes.HANDLE(-1).value:
                code = ctypes.get_last_error()
                if code == 32:
                    raise StartFileError("Another program is modifying the start script. Try again.")
                raise OSError(code, "open failed")
            descriptor = msvcrt.open_osfhandle(handle, os.O_RDONLY | os.O_BINARY)
        else:
            descriptor = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
        content = b""
        while len(content) <= MAX_BYTES and (chunk := os.read(descriptor, 65536)):
            content += chunk
    except OSError as exc:
        _release(descriptor)
        raise StartFileError("The start script is missing or can't be read. Select it again.") from exc
    if len(content) > MAX_BYTES:
        _release(descriptor)
        raise StartFileError("This file is too large for a start script.")
    if sys.platform == "win32":
        return content, descriptor
    _release(descriptor)
    return content, None


def _release(descriptor: Optional[int]) -> None:
    if descriptor is not None:
        try:
            os.close(descriptor)
        except OSError:
            pass


def _shell_for(content: bytes) -> str:
    first = content.split(b"\n", 1)[0].decode("utf-8", "replace")
    name = first[2:].split()[-1].rsplit("/", 1)[-1] if first.startswith("#!") and first[2:].split() else "sh"
    if name not in _SHELLS:
        raise StartFileError("The start script must be a shell script.")
    return f"/bin/{name}"


def _command(path: str, content: bytes) -> list[str] | str:
    if sys.platform == "win32":
        shell = os.path.join(os.environ.get("SystemRoot", r"C:\Windows"), "System32", "cmd.exe")
        return f'"{shell}" /d /s /c ""{path}""'
    # From the bytes just checked, so changing the file afterwards does nothing.
    return [_shell_for(content), "-c", content.decode("utf-8", "replace"), path]


# ── The server it starts ─────────────────────────────────────────


def on_this_computer(base_url: Optional[str]) -> bool:
    """Whether the address belongs to this computer: a start file cannot start a server anywhere else."""
    try:
        host = urlsplit(base_url or "").hostname
    except ValueError:
        return False
    if not host:
        return False
    if host == "localhost":
        return True
    try:
        address = ipaddress.ip_address(host)
    except ValueError:
        return False
    if address.is_loopback:
        return True
    if address.is_unspecified or address.is_multicast:
        return False
    try:
        with socket.socket(
            socket.AF_INET6 if address.version == 6 else socket.AF_INET, socket.SOCK_DGRAM
        ) as probe:
            probe.bind((host, 0))
        return True
    except OSError:
        return False


async def _answers(base_url: str) -> Optional[bool]:
    """True once it can answer, False while it is still loading, None when nothing is there."""
    parts = urlsplit(base_url)
    try:
        async with httpx.AsyncClient(timeout = 3.0, trust_env = False) as client:
            health = await client.get(f"{parts.scheme}://{parts.netloc}/health")
            if health.status_code in (200, 503):
                return health.status_code == 200
            models = await client.get(f"{base_url.rstrip('/')}/models")
            return models.status_code < 500
    except (httpx.ConnectError, httpx.ConnectTimeout):
        return None
    except httpx.HTTPError:
        return False


def _spawn(runner: _Runner, entry: dict) -> None:
    from utils.native_path_leases import child_env_without_native_path_secret
    from utils.process_lifetime import adopt_pid, child_popen_kwargs, spawn_on_lifetime_thread

    path = entry["path"]
    content, runner.held = _open_pinned(path)
    if hashlib.sha256(content).hexdigest() != entry["sha256"]:
        _let_go(runner)
        raise StartFileError(CHANGED)
    try:
        command = _command(path, content)
        runner.process = spawn_on_lifetime_thread(
            lambda: subprocess.Popen(
                command,
                cwd = os.path.dirname(path),
                env = child_env_without_native_path_secret(),
                stdin = subprocess.DEVNULL,
                stdout = subprocess.PIPE,
                stderr = subprocess.STDOUT,
                text = True,
                encoding = "utf-8",
                errors = "replace",
                creationflags = getattr(subprocess, "CREATE_NO_WINDOW", 0),
                **({} if sys.platform == "win32" else {"start_new_session": True}),
                **child_popen_kwargs(),
            )
        )
    except OSError as exc:
        _let_go(runner)
        raise StartFileError("The start script couldn't be run.") from exc
    adopt_pid(runner.process.pid)

    def drain(pipe) -> None:
        for line in pipe:
            runner.output.append(line.rstrip()[:400])

    threading.Thread(
        target = drain, args = (runner.process.stdout,), name = "taude-start-file", daemon = True
    ).start()


def _let_go(runner: _Runner) -> None:
    _release(runner.held)
    runner.held = None


def _kill(runner: _Runner) -> None:
    from utils.process_lifetime import forget_pid, terminate_pid

    process, runner.process = runner.process, None
    if process is not None:
        terminate_pid(process.pid, timeout = 10, owner_verified = True)
        try:
            process.wait(timeout = 5)
        except subprocess.TimeoutExpired:
            logger.warning("start_file.still_running", pid = process.pid)
        else:
            forget_pid(process.pid)
    _let_go(runner)


def _last_words(runner: _Runner) -> str:
    lines = [line for line in runner.output if line.strip()]
    errors = [line for line in lines if "error" in line.lower() or "failed" in line.lower()]
    return "\n".join((errors or lines)[-3:])


async def _bring_up(provider_id: str, base_url: str, entry: dict, runner: _Runner) -> None:
    loop = asyncio.get_running_loop()
    try:
        # One the owner started by hand is as good as ours.
        answers = await _answers(base_url)
        if answers is None:
            await asyncio.to_thread(_spawn, runner, entry)
        deadline = loop.time() + START_TIMEOUT_S
        ended = False
        while answers is not True:
            if loop.time() > deadline:
                raise StartFileError("The model did not start in time.")
            if not ended and runner.process is not None and runner.process.poll() is not None:
                if runner.process.returncode != 0 or not await _still_coming(base_url):
                    said = _last_words(runner)
                    raise StartFileError(
                        "The start script exited before the model was ready." + (f"\n{said}" if said else "")
                    )
                ended, deadline = True, loop.time() + AFTER_EXIT_S
            await asyncio.sleep(POLL_S)
            answers = await _answers(base_url)
        runner.state, runner.detail = "running", None
        logger.info("start_file.running", provider_id = provider_id)
    except BaseException as exc:
        await asyncio.shield(asyncio.to_thread(_kill, runner))
        if isinstance(exc, StartFileError):
            runner.state, runner.detail = "failed", str(exc)
            logger.warning("start_file.failed", provider_id = provider_id)
            return
        if isinstance(exc, asyncio.CancelledError):
            runner.state, runner.detail = "stopped", None
            raise
        runner.state, runner.detail = "failed", "The model could not be started."
        logger.exception("start_file.failed", provider_id = provider_id)


async def _still_coming(base_url: str) -> bool:
    """A script that ran `start server.exe` ends at once, with the server a moment behind."""
    for _ in range(10):
        if await _answers(base_url) is not None:
            return True
        await asyncio.sleep(POLL_S)
    return False


async def start(provider: dict) -> Optional[_Runner]:
    """Begin starting the connection's server unless it is already up. Returns at once."""
    provider_id, base_url = provider["id"], provider.get("base_url") or ""
    entry = await asyncio.to_thread(saved_for, provider_id)
    if entry is None:
        return None
    runner = _runners.setdefault(provider_id, _Runner())
    if runner.task is not None and not runner.task.done():
        return runner
    if runner.state == "running" and await _answers(base_url) is not None:
        return runner
    if runner.task is not None and not runner.task.done():
        return runner
    if not on_this_computer(base_url):
        runner.state = "failed"
        runner.detail = "Start scripts are only available for servers on this computer."
        return runner
    if runner.process is not None:
        await asyncio.to_thread(_kill, runner)
    runner.state, runner.detail = "starting", None
    runner.output.clear()
    runner.task = asyncio.create_task(_bring_up(provider_id, base_url, entry, runner))
    return runner


async def ensure_running(provider: Optional[dict]) -> None:
    """Wait until the connection's server can answer; raises StartFileError with why it cannot."""
    if not provider or not provider.get("id"):
        return
    runner = await start(provider)
    if runner is None:
        return
    if runner.task is not None:
        # Shielded: closing one chat must not stop the model for the others.
        await asyncio.shield(runner.task)
    if runner.state == "failed":
        raise StartFileError(runner.detail or "The model could not be started.")


async def stop(provider_id: str) -> None:
    runner = _runners.get(provider_id)
    if runner is None:
        return
    if runner.task is not None and not runner.task.done():
        runner.task.cancel()
        await asyncio.gather(runner.task, return_exceptions = True)
    await asyncio.to_thread(_kill, runner)
    runner.state, runner.detail = "stopped", None


async def start_on_open() -> None:
    """With the app: every connection whose owner asked for it."""
    from storage import providers_db
    from utils.account_context import OWNER, run_as

    wanted = {
        k for k, v in (await asyncio.to_thread(_saved)).items() if isinstance(v, dict) and v.get("on_open")
    }
    if not wanted:
        return
    for row in await asyncio.to_thread(run_as, OWNER, providers_db.list_providers):
        if row["id"] in wanted and row.get("is_enabled"):
            await start(row)


async def stop_all() -> None:
    await asyncio.gather(*(stop(provider_id) for provider_id in list(_runners)))
