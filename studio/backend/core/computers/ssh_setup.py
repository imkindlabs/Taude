# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Putting Taude on a server that only has SSH. Nobody types a command there.

What is sent is this computer's own copy of Taude's server, so both ends always speak the same. The rest
(Python, the parts it is built from, the engine for models) that computer fetches itself, into one folder
of the person who signs in: nothing asks for administrator rights, and deleting the folder undoes it all."""

from __future__ import annotations

import asyncio
import base64
import csv
import hashlib
import io
import shlex
import tempfile
import zipfile
from importlib import metadata
from pathlib import Path
from typing import Any, Callable, Optional

from core.computers.ssh import UNFINISHED, Failed, Far
from loggers import get_logger

logger = get_logger(__name__)

UV_VERSION = "0.13.5"
# The same files and checksums as in install.sh; tests/test_computers_ssh.py compares them.
UV_FILES = {
    ("Linux", "x86_64"): (
        "uv-x86_64-unknown-linux-gnu.tar.gz", "f68d291c75783122dad58ab77def0e13f3233f358731db5d6d7e8715603b928f"),
    ("Linux", "aarch64"): (
        "uv-aarch64-unknown-linux-gnu.tar.gz", "4bb69cf95ed13f23713bb7bc09f241896ea0c75b7c557e615a20604b82f9c403"),
    ("Darwin", "x86_64"): (
        "uv-x86_64-apple-darwin.tar.gz", "b0f52b0e3945b4107d89024ea38e625683011fbfc05a0d98f9fa2d6dcee28c66"),
    ("Darwin", "aarch64"): (
        "uv-aarch64-apple-darwin.tar.gz", "743f85035a1996ecb350659e01cd9faea9709829be09b1b4b03c73eaf3c9cd73"),
}
NEEDS_KB = 4 * 1024 * 1024
STEPS = ("python", "taude", "parts", "engine", "start")
_PACKAGE = "unsloth"
_LONG = 45 * 60

Tell = Callable[[str, str], None]


def _machine(far: Far) -> str:
    return {"amd64": "x86_64", "arm64": "aarch64"}.get(far.machine.lower(), far.machine.lower())


def why_not(far: Far) -> Optional[str]:
    """A short word when Taude cannot be set up there, or None."""
    if far.windows:
        return "windows_by_hand"
    if (far.system, _machine(far)) not in UV_FILES:
        return "other_system"
    if far.system == "Linux":
        try:
            major, minor = (int(part) for part in far.libc.split()[-1].split(".")[:2])
        except (ValueError, IndexError):
            return "other_system"
        if (major, minor) < (2, 28):
            return "old_system"
    if far.free_kb and far.free_kb < NEEDS_KB:
        return "no_room"
    return None


def _fetch_uv(far: Far, tell: Callable[[int], None]) -> bytes:
    import httpx

    name, wanted = UV_FILES[(far.system, _machine(far))]
    url = f"https://github.com/astral-sh/uv/releases/download/{UV_VERSION}/{name}"
    data = bytearray()
    try:
        with httpx.stream("GET", url, follow_redirects = True, timeout = 60) as reply:
            reply.raise_for_status()
            whole = int(reply.headers.get("content-length") or 0)
            for piece in reply.iter_bytes(65536):
                data += piece
                if whole:
                    tell(min(100, len(data) * 100 // whole))
    except httpx.HTTPError as problem:
        raise Failed("no_internet", str(problem)) from None
    if hashlib.sha256(data).hexdigest() != wanted:
        raise Failed("failed", "The downloaded installer is not the expected one.")
    return bytes(data)


def make_wheel(folder: Path) -> Path:
    """Pack the installed copy again, without the window: the one here shows that computer."""
    try:
        package = metadata.distribution(_PACKAGE)
    except metadata.PackageNotFoundError:
        raise Failed("failed", "This copy of Taude was not installed as a package.") from None
    files = package.files or []
    direct = package.read_text("direct_url.json") or ""
    if '"editable": true' in direct or len(files) < 100:
        raise Failed("failed", "This copy runs from its source folder and cannot be sent.")
    info = f"{_PACKAGE}-{package.version}.dist-info"
    target = folder / f"{_PACKAGE}-{package.version}-py3-none-any.whl"
    record = io.StringIO()
    rows = csv.writer(record, lineterminator = "\n")
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED, compresslevel = 6) as wheel:
        for one in files:
            name = one.as_posix()
            if name.startswith("..") or "__pycache__" in one.parts or name.startswith("studio/frontend/"):
                continue
            if name.startswith(info) and one.name in ("RECORD", "INSTALLER", "REQUESTED", "direct_url.json"):
                continue
            path = Path(str(one.locate()))
            if not path.is_file():
                continue
            data = path.read_bytes()
            wheel.writestr(name, data)
            digest = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).rstrip(b"=").decode("ascii")
            rows.writerow((name, f"sha256={digest}", len(data)))
        rows.writerow((f"{info}/RECORD", "", ""))
        wheel.writestr(f"{info}/RECORD", record.getvalue())
    return target


async def _send(far: Far, data: bytes, target: str, tell: Callable[[int], None]) -> None:
    """Through a plain ``cat``: not every server lets files in another way."""
    import asyncssh

    path = shlex.quote(target)
    command = f"exec sh -c {shlex.quote(f'mkdir -p $(dirname {path}) && cat > {path}')}"
    try:
        process = await far.connection.create_process(command, encoding = None, request_pty = False)
        sent = 0
        while sent < len(data):
            process.stdin.write(data[sent : sent + 65536])
            sent += 65536
            await process.stdin.drain()
            tell(min(100, sent * 100 // len(data)))
        process.stdin.write_eof()
        await asyncio.wait_for(process.wait_closed(), 600)
    except (asyncssh.Error, OSError, asyncio.TimeoutError) as problem:
        raise Failed("cut", str(problem)) from None
    if process.exit_status != 0:
        raise Failed("failed", f"{target} could not be written.")


async def _do(far: Far, text: str, hear: Callable[[str], None]) -> None:
    code, said = await far.script("set -e\n" + text, timeout = _LONG, hear = hear)
    if code != 0:
        lines = [row for row in said.splitlines() if row.strip()]
        code_word = "no_internet_there" if any(
            word in said.lower() for word in ("dns error", "could not resolve", "failed to lookup", "network is unreachable")
        ) else "failed"
        raise Failed(code_word, "\n".join(lines[-12:])[-1500:])


async def set_up(far: Far, tell: Tell) -> None:
    """Install, and set ``far.python``. Safe to run again after it broke off: what is there is kept."""
    reason = why_not(far)
    if reason:
        raise Failed(reason)
    home, uv = far.home, f"{far.home}/bin/uv"
    python = f"{home}/unsloth_studio/bin/python"
    env = f"export UV_CACHE_DIR={shlex.quote(home + '/cache/uv')} UV_PYTHON_INSTALL_DIR={shlex.quote(home + '/python')} " \
          f"UV_NO_PROGRESS=1 UNSLOTH_STUDIO_HOME={shlex.quote(home)} PYTHONUTF8=1\ncd {shlex.quote(home)}\n"

    def heard(step: str) -> Callable[[str], None]:
        return lambda row: tell(step, row.strip()[:200])

    tell("python", "")
    # As long as this file is there, whoever looks sees a set-up that broke off, not a Taude to use.
    _, had = await far.script(f"""
mkdir -p {shlex.quote(home)}/bin && : > {shlex.quote(f'{home}/{UNFINISHED}')}
[ -x {shlex.quote(uv)} ] && {shlex.quote(uv)} --version
exit 0
""")
    if f"uv {UV_VERSION}" not in had:
        # Fetched here and sent on: that computer may have neither curl nor wget.
        loop = asyncio.get_running_loop()

        def fetched(part: int) -> None:
            loop.call_soon_threadsafe(tell, "python", f"{part // 2}%")

        packed = await asyncio.to_thread(_fetch_uv, far, fetched)
        await _send(far, packed, f"{home}/bin/uv.tar.gz", lambda part: tell("python", f"{50 + part // 2}%"))
        await _do(far, f"""
cd {shlex.quote(home)}/bin
tar -xzf uv.tar.gz --strip-components=1
rm -f uv.tar.gz uvx uvw
chmod 755 uv
""", heard("python"))
    await _do(far, env + f"""
[ -x {shlex.quote(python)} ] || {shlex.quote(uv)} venv --python 3.12 {shlex.quote(home + '/unsloth_studio')}
""", heard("python"))

    tell("taude", "")
    with tempfile.TemporaryDirectory() as folder:
        wheel = await asyncio.to_thread(make_wheel, Path(folder))
        data = await asyncio.to_thread(wheel.read_bytes)
    there = f"{home}/cache/{wheel.name}"
    await _send(far, data, there, lambda part: tell("taude", f"{part}%"))

    tell("parts", "")
    pip = f"{shlex.quote(uv)} pip install --python {shlex.quote(python)}"
    await _do(far, env + f"""
{pip} --reinstall-package {_PACKAGE} {shlex.quote(f'{_PACKAGE}[studio] @ file://{there}')}
site=$({shlex.quote(python)} -c 'import studio, os; print(os.path.dirname(studio.__file__))')
{pip} --no-deps -r "$site/backend/requirements/no-torch-runtime.txt"
{shlex.quote(python)} -c 'import sys; from studio import install_manifest as record; sys.exit(not record.write_manifest(steps_total = 1, no_torch = True))'
rm -f {shlex.quote(there)}
""", heard("parts"))

    tell("engine", "")
    try:
        await _do(far, env + f"""
site=$({shlex.quote(python)} -c 'import studio, os; print(os.path.dirname(studio.__file__))')
UNSLOTH_PROGRESS_PERCENT_STEP=5 {shlex.quote(python)} "$site/install_llama_prebuilt.py" \\
  --install-dir {shlex.quote(home + '/llama.cpp')} --llama-tag latest --published-repo unslothai/llama.cpp
""", heard("engine"))
    except Failed as problem:
        # Taude itself offers to fetch it again, and models from other places work without it.
        logger.warning("computers.ssh.engine reason=%s", problem.text[-300:])
    await _do(far, f"rm -f {shlex.quote(f'{home}/{UNFINISHED}')}", heard("engine"))
    far.python = python
