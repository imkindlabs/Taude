# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The sealed door on the app's own port. A computer that signed in here over SSH comes out of the
loopback, so nothing more has to listen for it, and nothing on the network can reach this one."""

from __future__ import annotations

from typing import Any, Optional

PATH = "/b/1"


class LoopbackDoor:
    def __init__(self, app: Any) -> None:
        self.app = app
        self._door: Optional[Any] = None

    async def __call__(self, scope: dict, receive: Any, send: Any) -> None:
        if scope["type"] != "http" or scope["path"] != PATH or scope["method"] != "POST":
            await self.app(scope, receive, send)
            return
        from starlette.requests import Request

        from utils.client_ip import is_direct_local_request

        if not is_direct_local_request(Request(scope)):
            await self.app(scope, receive, send)
            return
        if self._door is None:
            from core.linked_devices.gate import SSH, DeviceGate

            self._door = DeviceGate(self.app).via(SSH)
        await self._door(scope, receive, send)
