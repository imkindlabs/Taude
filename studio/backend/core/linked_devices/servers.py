# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The owner's own model servers: programs on this computer, or in the same house, that a connection leads to.
They are asked whether they are up and what their model can do. Asking never starts or loads anything."""

from __future__ import annotations

import asyncio
from dataclasses import dataclass
from ipaddress import ip_address
from typing import Any, Optional
from urllib.parse import urlsplit

ON, STARTING, DOWN = "on", "starting", "off"
_ASKED_OF_EACH = 4


@dataclass(frozen = True)
class Said:
    """What a server's template and settings say about its model."""

    reasoning: Optional[dict]
    context: Optional[int]


_said: dict[tuple[str, str, str], Said] = {}
_state: dict[tuple[str, str], str] = {}


def is_near(address: Optional[str]) -> bool:
    """Whether a connection leads to this computer or one on the same network, and not to a company."""
    try:
        host = (urlsplit(address or "").hostname or "").lower().rstrip(".")
    except ValueError:
        return False
    if host == "localhost" or host.endswith((".localhost", ".local", ".lan", ".home.arpa")):
        return True
    try:
        place = ip_address(host)
    except ValueError:
        return False
    return (place.is_private or place.is_loopback or place.is_link_local) and not place.is_unspecified


def _door(connection: dict) -> tuple[str, str]:
    return str(connection.get("id") or ""), str(connection.get("base_url") or "")


def said(connection: dict, model: str) -> Optional[Said]:
    return _said.get((*_door(connection), model))


def state(connection: dict) -> Optional[str]:
    """``on``, ``starting`` or ``off`` as of the last time it was asked; None for one that never was."""
    return _state.get(_door(connection))


async def _look(connection: dict, patience: float) -> str:
    import httpx

    from core.inference.external_provider import _client

    # Windows takes two seconds to say that nobody listens at a port, so a call nobody takes counts as off.
    root = str(connection["base_url"]).rstrip("/")
    llama = connection["provider_type"] == "llama_cpp"
    url = f"{root.removesuffix('/v1')}/health" if llama else f"{root}/models"
    try:
        status = (await _client().get(url, timeout = patience)).status_code
    except httpx.ReadTimeout:
        # It took the call and is busy with something else.
        return ON
    except httpx.HTTPError:
        return DOWN
    # llama.cpp says 503 while it loads its model. Any other answer, a refused key too, comes from one that is up.
    return STARTING if llama and status == 503 else ON


async def _ask(connection: dict, patience: float) -> None:
    from core.inference.external_provider import ExternalProviderClient, _served_reasoning

    now = _state[_door(connection)] = await _look(connection, patience * 0.6)
    if now != ON or connection["provider_type"] != "llama_cpp":
        return
    # Without the saved key: a server that wants one just says nothing.
    client = await asyncio.to_thread(
        ExternalProviderClient, provider_type = "llama_cpp", base_url = connection["base_url"], api_key = ""
    )
    for model in [name for name in connection.get("models") or [] if isinstance(name, str)][:_ASKED_OF_EACH]:
        template = await client.served_chat_template(model, autoload = False)
        if template:
            reasoning = await asyncio.to_thread(_served_reasoning, template, model)
            _said[(*_door(connection), model)] = Said(reasoning, await client.served_context_window(model))


async def ask(connections: list[dict], patience: float = 1.5) -> None:
    """Ask them all at once, and wait no longer than ``patience`` seconds for it."""

    def own(row: dict[str, Any]) -> bool:
        # A llama.cpp server is the owner's wherever it stands.
        return bool(row["is_enabled"] and row.get("base_url")) and (
            row["provider_type"] == "llama_cpp" or is_near(row["base_url"])
        )

    asking = [asyncio.create_task(_ask(row, patience)) for row in connections if own(row)]
    if not asking:
        return
    _done, late = await asyncio.wait(asking, timeout = patience)
    for task in late:
        task.cancel()
    # A server that is off or odd is no reason to have no list.
    await asyncio.gather(*asking, return_exceptions = True)
