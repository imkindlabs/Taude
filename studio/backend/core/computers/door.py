# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Runs on the computer at the far end of an SSH connection, called by ``core.computers.ssh`` at this end.

Who can sign in there over SSH may use Taude there. So it sees to it that a server is running, gives the
caller a key of its own, and says on which port of the loopback the server listens. The rest goes over the
same sealed line as to a computer in the next room (``core.linked_devices.gate``).

    python -m studio.door open --name Desk --platform windows [--id 0011223344556677]
    python -m studio.door open --name Pixel --model "Google Pixel 9" --platform "Android 16" --level full
    python -m studio.door give < what.json
    python -m studio.door had
    python -m studio.door close --id 0011223344556677
    python -m studio.door stop
    python -m studio.door wake

``wake`` is for the machine itself: set-up.sh of the phone has it run whenever a rented machine starts.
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
MARK = "@taude "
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


def _being_set_up() -> bool:
    """Whether set-up.sh is at work here, as android/app/src/main/assets/cloud/look.sh asks it."""
    import psutil

    try:
        pid = int((_root() / "set-up.pid").read_text(encoding = "utf-8"))
        return any("set-up.sh" in word for word in psutil.Process(pid).cmdline())
    except (OSError, ValueError, psutil.Error):
        return False


def _command(port: int) -> list[str]:
    return [sys.executable, "-m", "unsloth_cli", "studio", "--api-only", "-H", "127.0.0.1", "-p", str(port)]


def _alone():
    """One caller at a time looks for a server and starts one. The next one then finds it, instead of starting its own."""
    from filelock import FileLock

    return FileLock(_root() / ".server-for-ssh.lock", timeout = _START_SECONDS)


def _begun():
    """The server started for callers like this and its port, also while it does not answer yet."""
    import psutil

    try:
        noted = json.loads((_root() / _OWN).read_text(encoding = "utf-8"))
        process, port = psutil.Process(int(noted["pid"])), int(noted["port"])
        words = process.cmdline()
    except (OSError, ValueError, KeyError, psutil.Error):
        return None
    return (process, port) if "studio" in " ".join(words) and str(port) in words else None


def _launch():
    """A server of its own that stays when the connection ends, so long work goes on."""
    import psutil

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
            made = psutil.Popen(
                command, stdin = subprocess.DEVNULL, stdout = log, stderr = log, cwd = root, **apart
            )
        except OSError:
            if sys.platform != "win32":
                raise
            # Not every Windows service lets its children leave.
            made = psutil.Popen(
                command, stdin = subprocess.DEVNULL, stdout = log, stderr = log, cwd = root, creationflags = flags
            )
    # At once: the connection may end before it answers, and whoever comes next should wait for this one.
    (root / _OWN).write_text(json.dumps({"pid": made.pid, "port": port}), encoding = "utf-8")
    return made, port


def _start() -> int:
    """The port of a server that answers: the one that is on its way already, or a new one."""
    import psutil

    server, port = _begun() or _launch()
    until = time.monotonic() + _START_SECONDS
    while time.monotonic() < until:
        if _answers(port):
            return port
        try:
            server.wait(0.4)
            break
        except psutil.TimeoutExpired:
            continue
    else:
        server.kill()
    (_root() / _OWN).unlink(missing_ok = True)
    tail = (_root() / "logs" / "server-for-ssh.log").read_text(encoding = "utf-8", errors = "replace")[-1500:]
    raise RuntimeError(tail.strip() or "The server did not start.")


def _running_or_started() -> int:
    with _alone():
        port = running()
        if port is None:
            if _being_set_up():
                # Its files are being replaced: a server started now would run with half of the old ones.
                raise RuntimeError("An update is in progress.")
            port = _start()
        return port


def open_door(name: str, platform: str, known_id: Optional[str], level: str = "", model: str = "") -> dict:
    from auth.storage import DEFAULT_ADMIN_USERNAME
    from core.linked_devices import access, box, link, pairing
    from core.linked_devices.gate import SSH
    from storage import linked_devices_db as devices

    port = running()
    if port is None:
        _say(step = "start")
        port = _running_or_started()
    told: dict = {"port": port, "computer": link.computer_name(), "platform": link.platform_name()}
    if known_id:
        device = devices.get(known_id)
        if device is None or devices.key_of(known_id) is None:
            # Taken off the list over there. Being able to sign in is no reason to put it back unasked.
            return {**told, "gone": True}
        return {**told, "id": known_id}
    key = box.new_key()
    device = devices.add(
        subject = DEFAULT_ADMIN_USERNAME, name = name, model = model, platform = platform, key = key,
        # A phone is a phone here too: what it may do does not depend on the way it came.
        level = access.FULL if level == access.FULL else access.ALL,
    )
    # Says that this one comes by SSH, which is what opens the loopback to a phone.
    devices.seen(device["id"], SSH)
    return {**told, "id": device["id"], "key": pairing.b64(key)}


def _stop_own() -> bool:
    """End the server that was started for callers like this. Whether there was one."""
    import psutil

    own = _root() / _OWN
    stopped = False
    try:
        noted = json.loads(own.read_text(encoding = "utf-8"))
        process = psutil.Process(int(noted["pid"]))
        # One that is still starting answers nobody yet. It has its port among its words.
        if _begun() or running() == noted["port"] and "studio" in " ".join(process.cmdline()):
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

    gone = devices.get(known_id)
    devices.remove(known_id)
    left = devices.list_all()
    # Only a computer always comes this way. A phone may have, so with one of those left the server stays when a phone goes.
    if not any(device["level"] == access.ALL for device in left):
        if not left or gone is None or gone["level"] == access.ALL:
            _stop_own()
    return {"closed": True}


def had() -> dict:
    """What models and which GitHub account this computer can use, without any key."""
    from core import github_account
    from storage import providers_db

    return {
        "keys": [
            {"id": one["id"], "kind": one["provider_type"], "name": one["display_name"], "base": one["base_url"], "models": one["models"]}
            for one in providers_db.list_providers()
        ],
        "github": github_account.status()["login"],
    }


def _give_key(told: dict) -> None:
    """A way to models, as the person keeps it on the phone. The same place twice is the same one, with its new key."""
    import uuid

    from core.inference.providers import get_connectable_provider_info, validate_provider_base_url
    from storage import credential_secrets, providers_db

    kind, key = str(told["kind"]), str(told.get("key") or "").strip()
    info = get_connectable_provider_info(kind)
    if info is None:
        raise ValueError(f"This version of Taude doesn't support {kind}. Update it first.")
    base = validate_provider_base_url(str(told.get("base") or info["base_url"]))
    models = [one for one in told.get("models") or [] if isinstance(one, str) and one]
    if not models:
        raise ValueError("No model is selected.")
    known = [one for one in told.get("known") or [] if isinstance(one, str) and one]
    before = next(
        (one for one in providers_db.list_providers() if (one["provider_type"], one["base_url"]) == (kind, base)), None)
    made = before["id"] if before else uuid.uuid4().hex[:16]
    if before:
        providers_db.update_provider(made, models = models, available_models = known or models, is_enabled = True)
    else:
        providers_db.create_provider(
            id = made, provider_type = kind, display_name = str(told.get("name") or info["display_name"])[:80], base_url = base,
            models = models, available_models = known or models,
            api_type = "messages" if kind == "custom" and told.get("anthropic") else "chat_completions",
        )
    if key:
        try:
            credential_secrets.save_provider_api_key(made, key)
        except Exception:
            if before is None:
                providers_db.delete_provider(made)
            raise


def give(told: dict) -> dict:
    """What the person hands over from the phone: keys for models and the sign-in for GitHub. ``drop`` takes keys back,
    and an empty sign-in signs out."""
    from core import github_account
    from storage import credential_secrets, providers_db

    for made in told.get("drop") or []:
        credential_secrets.delete_provider_api_key(str(made))
        providers_db.delete_provider(str(made))
    for one in told.get("keys") or []:
        _give_key(one)
    if told.get("github"):
        github_account.connect_token(str(told["github"]))
    elif "github" in told:
        github_account.disconnect()
    return had()


def stop() -> dict:
    """Before an update. A server somebody started there by hand is theirs to restart."""
    _stop_own()
    return {"stopped": running() is None}


def wake() -> dict:
    """The machine has just started. What was planned here goes on without waiting for its owner to look in."""
    from storage import linked_devices_db as devices

    # With nobody linked any more there is no owner left who would want that.
    return {"port": _running_or_started() if devices.list_all() else None}


def main(arguments: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(prog = "door")
    parser.add_argument("what", choices = ("open", "close", "stop", "wake", "give", "had"))
    parser.add_argument("--name", default = "Computer")
    parser.add_argument("--platform", default = "")
    parser.add_argument("--model", default = "")
    parser.add_argument("--level", default = "")
    parser.add_argument("--id")
    asked = parser.parse_args(arguments)
    try:
        if asked.what == "close":
            _say(**close_door(asked.id or ""))
        elif asked.what == "stop":
            _say(**stop())
        elif asked.what == "wake":
            _say(**wake())
        elif asked.what == "give":
            # Not on the command line, where every program on this computer could read it.
            _say(**give(json.loads(sys.stdin.buffer.read())))
        elif asked.what == "had":
            _say(**had())
        else:
            _say(**open_door(asked.name[:60], asked.platform[:40], asked.id, asked.level, asked.model[:60]))
        return 0
    except Exception as problem:  # noqa: BLE001 - the caller shows it, there is nobody here to read it
        _say(error = f"{type(problem).__name__}: {problem}"[-1800:])
        return 1


if __name__ == "__main__":
    # Nothing here is meant for whoever sits in front of that computer.
    os.environ.setdefault("PYTHONUTF8", "1")
    sys.exit(main())
