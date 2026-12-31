# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The sealed door on the app's own port. A computer that signed in here over SSH comes out of the
loopback, so nothing more has to listen for it, and nothing on the network can reach this one."""

from __future__ import annotations

from typing import Any, Optional

PATH = "/b/1"


class LoopbackDoor:
    def __init__(self, app: Any) -> None:
        self.app = app
        self._door: Optional[Any] = None
        self._whole: Any = None

    async def _inside(self, scope: dict, receive: Any, send: Any) -> None:
        # This sits below the point where the app writes itself into a request, so it is done here.
        scope["app"] = self._whole
        await self.app(scope, receive, send)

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

            self._door = DeviceGate(self._inside).via(SSH)
            self._whole = scope.get("app")
        await self._door(scope, receive, send)
