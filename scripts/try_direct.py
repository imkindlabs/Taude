# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Run with the Python of an installed Taude: calls itself over the direct line, as a phone in another network would."""

import asyncio
import importlib.util
import os
import platform
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

sys.path.insert(0, str(Path(importlib.util.find_spec("studio").origin).parent / "backend"))

from core.linked_devices import direct  # noqa: E402

if not direct.available():
    # iroh has no build for these, and they keep the tunnel.
    without = (sys.platform, platform.machine().lower()) in {("darwin", "x86_64"), ("win32", "arm64")}
    print("no direct line on this kind of computer" if without else "PROBLEM: the direct line is missing")
    sys.exit(0 if without else 1)

SAID = os.urandom(200_000)


class Gate(BaseHTTPRequestHandler):
    def log_message(self, *_: object) -> None: ...

    def do_POST(self) -> None:
        self.rfile.read(int(self.headers["Content-Length"]))
        self.send_response(200)
        self.send_header("Content-Length", str(len(SAID)))
        self.end_headers()
        self.wfile.write(SAID)


async def call(address: str) -> bytes:
    import httpx

    async with httpx.AsyncClient(timeout=30) as client:
        return (await client.post(await direct.door(address), content=b"hello")).content


gate = ThreadingHTTPServer(("127.0.0.1", 0), Gate)
threading.Thread(target=gate.serve_forever, daemon=True).start()
host = direct.Host(os.urandom(32), lambda: gate.server_address[1])
host.start()
until = time.monotonic() + 60
while not host.online and time.monotonic() < until:
    time.sleep(0.2)
began = time.monotonic()
whole = host.online and asyncio.run(call(host.address)) == SAID
print(f"the direct line answers, {time.monotonic() - began:.1f} s" if whole else "PROBLEM: the direct line does not answer")
sys.stdout.flush()
os._exit(0 if whole else 1)
