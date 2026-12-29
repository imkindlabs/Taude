# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Runs on the computer at the far end of an SSH connection, called by ``core.computers.ssh`` at this end.

Who can sign in there over SSH may use Bleep there. So it sees to it that a server is running, gives the
caller a key of its own, and says on which port of the loopback the server listens. The rest goes over the
same sealed line as to a computer in the next room (``core.linked_devices.gate``).

    python -m studio.door open --name Desk --platform windows [--id 0011223344556677]
    python -m studio.door close --id 0011223344556677
    python -m studio.door stop
"""

from __future__ import annotations

import argparse
import json
import os
import socket
import subprocess
import sys
import time
import urllib.request
from pathlib import Path
from typing import Optional

# Before each line meant for the caller; everything else on the way is noise of the shell over there.
MARK = "@bleep "
_START_SECONDS = 240
_STOP_SECONDS = 20
_OWN = "server-for-ssh.json"


def _say(**told: object) -> None:
    print(MARK + json.dumps(told), flush = True)


def _root() -> Path:
    from utils.paths import studio_root

    return Path(studio_root())


def _answers(port: int) -> bool:
    try:
        # Never through a proxy: this is the same computer.
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(f"http://127.0.0.1:{port}/api/health", timeout = 5) as reply:
            return reply.status == 200
    except (OSError, ValueError):
        return False


def running() -> Optional[int]:
    """The port of a server that is already there, whoever started it."""
    import run

    for path in sorted(_root().glob(run.PID_FILE_GLOB)):
        record = run._read_pid_record(path)
        port = path.stem.split("-")[1]
        if record is None or not port.isdigit():
            continue
        pid, created, _address = record
        if run._pid_alive(pid) and run._pid_is_studio_backend(pid, [created]) and _answers(int(port)):
            return int(port)
    return None


def _command(port: int) -> list[str]:
    return [sys.executable, "-m", "unsloth_cli", "studio", "--api-only", "-H", "127.0.0.1", "-p", str(port)]


def _start() -> int:
    """A server of its own that stays when the connection ends, so long work goes on."""
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    root = _root()
    logs = root / "logs"
    logs.mkdir(parents = True, exist_ok = True)
    command = _command(port)
    apart: dict = {"start_new_session": True}
    if sys.platform == "win32":
        flags = subprocess.CREATE_NEW_PROCESS_GROUP | subprocess.CREATE_NO_WINDOW
        apart = {"creationflags": flags | subprocess.CREATE_BREAKAWAY_FROM_JOB}
    with open(logs / "server-for-ssh.log", "wb") as log:
        try:
            made = subprocess.Popen(
                command, stdin = subprocess.DEVNULL, stdout = log, stderr = log, cwd = root, **apart
            )
        except OSError:
            if sys.platform != "win32":
                raise
            # Not every Windows service lets its children leave.
            made = subprocess.Popen(
                command, stdin = subprocess.DEVNULL, stdout = log, stderr = log, cwd = root, creationflags = flags
            )
    until = time.monotonic() + _START_SECONDS
    while time.monotonic() < until:
        if _answers(port):
            (root / _OWN).write_text(json.dumps({"pid": made.pid, "port": port}), encoding = "utf-8")
            return port
        if made.poll() is not None:
            break
        time.sleep(0.4)
    if made.poll() is None:
        made.kill()
    tail = (logs / "server-for-ssh.log").read_text(encoding = "utf-8", errors = "replace")[-1500:]
    raise RuntimeError(tail.strip() or "The server did not start.")


def open_door(name: str, platform: str, known_id: Optional[str]) -> dict:
    from auth.storage import DEFAULT_ADMIN_USERNAME
    from core.linked_devices import access, box, link, pairing
    from storage import linked_devices_db as devices

    port = running()
    if port is None:
        _say(step = "start")
        port = _start()
    told: dict = {"port": port, "computer": link.computer_name(), "platform": link.platform_name()}
    if known_id:
        device = devices.get(known_id)
        if device is None or devices.key_of(known_id) is None:
            # Taken off the list over there. Being able to sign in is no reason to put it back unasked.
            return {**told, "gone": True}
        return {**told, "id": known_id}
    key = box.new_key()
    device = devices.add(
        subject = DEFAULT_ADMIN_USERNAME, name = name, model = "", platform = platform, level = access.ALL, key = key,
    )
    return {**told, "id": device["id"], "key": pairing.b64(key)}


def _stop_own() -> bool:
    """End the server that was started for callers like this. Whether there was one."""
    import psutil

    own = _root() / _OWN
    stopped = False
    try:
        noted = json.loads(own.read_text(encoding = "utf-8"))
        process = psutil.Process(int(noted["pid"]))
        if running() == noted["port"] and "studio" in " ".join(process.cmdline()):
            process.terminate()
            stopped = True
            process.wait(_STOP_SECONDS)
    except psutil.TimeoutExpired:
        process.kill()
    except (OSError, ValueError, KeyError, psutil.Error):
        pass
    own.unlink(missing_ok = True)
    return stopped


def close_door(known_id: str) -> dict:
    """Forget the caller. The server goes too, if it was started for callers like this and none is left."""
    from core.linked_devices import access
    from storage import linked_devices_db as devices

    devices.remove(known_id)
    if not any(device["level"] == access.ALL for device in devices.list_all()):
        _stop_own()
    return {"closed": True}


def stop() -> dict:
    """Before an update. A server somebody started there by hand is theirs to restart."""
    _stop_own()
    return {"stopped": running() is None}


def main(arguments: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(prog = "door")
    parser.add_argument("what", choices = ("open", "close", "stop"))
    parser.add_argument("--name", default = "Computer")
    parser.add_argument("--platform", default = "")
    parser.add_argument("--id")
    asked = parser.parse_args(arguments)
    try:
        if asked.what == "close":
            _say(**close_door(asked.id or ""))
        elif asked.what == "stop":
            _say(**stop())
        else:
            _say(**open_door(asked.name[:60], asked.platform[:40], asked.id))
        return 0
    except Exception as problem:  # noqa: BLE001 - the caller shows it, there is nobody here to read it
        _say(error = f"{type(problem).__name__}: {problem}"[-1800:])
        return 1


if __name__ == "__main__":
    # Nothing here is meant for whoever sits in front of that computer.
    os.environ.setdefault("PYTHONUTF8", "1")
    sys.exit(main())
