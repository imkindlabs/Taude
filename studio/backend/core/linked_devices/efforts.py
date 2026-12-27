# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Which stops the effort bar has for a model, lowest first. The device shows exactly these, so nobody
picks a level the model does not have."""

from __future__ import annotations

import asyncio
import re
from typing import Any, Optional

OFF = "off"
_SCALE = ("minimal", "low", "medium", "high", "xhigh", "max")
_USUAL = ["low", "medium", "high"]


def _ordered(levels: Any) -> list[str]:
    known = set(levels) if isinstance(levels, (list, tuple)) else set()
    return [level for level in _SCALE if level in known]


def stops(flags: Optional[dict]) -> list[str]:
    """For a model on this computer, from what its own template can do."""
    if not flags or not (flags.get("supports_reasoning") or flags.get("reasoning")):
        return []
    offered = flags.get("reasoning_effort_levels") or []
    always_on = flags.get("reasoning_always_on") is True
    style = flags.get("reasoning_style")
    if style == "enable_thinking":
        # Thinking is only on or off.
        return [] if always_on else [OFF, "high"]
    levels = _ordered(offered) or list(_USUAL)
    may_stop = not always_on and (style != "reasoning_effort" or "none" in offered)
    return [OFF, *levels] if may_stop else levels


# What a service takes of the levels a model knows, as in CATALOG_REASONING_WIRE of the desktop.
# Not named here: all of them. An empty list: thinking is only on or off.
_TAKES = {
    "gemini": _SCALE,
    "vertex": _SCALE,
    "mistral": ("high",),
    "kimi": (),
    "qwen": (),
    "cohere": (),
    "deepseek": ("low", "high", "max"),
    "xai": ("low", "medium", "high", "xhigh"),
    "azure": ("minimal", "low", "medium", "high", "xhigh"),
}
# These have no switch of their own: off is a level, or it is not there.
_OFF_IS_A_LEVEL = ("openai", "azure")
# They serve a model under any name its owner gave it, so it is looked up by that name everywhere.
_OWN_SERVERS = ("llama_cpp", "vllm")

# What a llama.cpp server says about the model it runs, from its own template: the stops, and where it stands unasked.
_served: dict[tuple[str, str, str], tuple[list[str], Optional[str]]] = {}
_indexed: Optional[tuple[dict, dict[str, dict], dict[str, dict]]] = None


def _from_catalog(entry: dict, kind: str) -> list[str]:
    if not entry.get("reasoning"):
        return []
    known = entry.get("efforts") or []
    takes = _TAKES.get(kind)
    levels = [level for level in _ordered(known) if takes is None or level in takes]
    may_stop = "none" in known or (entry.get("toggle") is True and kind not in _OFF_IS_A_LEVEL)
    if not levels:
        return [OFF, "high"] if may_stop else []
    return [OFF, *levels] if may_stop else levels


def _names(providers: Any, catalog: dict) -> tuple[dict[str, dict], dict[str, dict]]:
    """Every model by its bare name and by its family, made once for each catalogue."""
    global _indexed
    if _indexed is None or _indexed[0] is not catalog:
        names: dict[str, dict] = {}
        families: dict[str, dict] = {}
        for space in providers._NAME_INDEX_NAMESPACES:
            for known, entry in (catalog.get(space) or {}).items():
                if isinstance(entry, dict):
                    name = providers._bare_model_name(known)
                    names.setdefault(name, entry)
                    if (family := providers._model_family(name)) != name:
                        families.setdefault(family, entry)
        _indexed = (catalog, names, families)
    return _indexed[1], _indexed[2]


def _by_name(providers: Any, catalog: dict, model: str) -> Optional[dict]:
    """``resolveLocalServerCatalogEntry`` of the desktop: the same model under another service's name."""
    path = re.sub(r"-gguf(?=$|:)", "", model.strip().replace("\\", "/"), flags = re.I)
    bare = providers._bare_model_name(re.sub(r"-\d{5}-of-\d{5}(?=\.gguf$)", "", path, flags = re.I))
    names, families = _names(providers, catalog)
    for name in dict.fromkeys((bare, re.sub(r"-\d{4}$", "", bare))):
        found = names.get(name) or families.get(providers._model_family(name))
        if found:
            return found
    return None


def connection_stops(kind: str, model: str, connection: Optional[dict] = None) -> list[str]:
    """For a model behind a connection; empty when nothing is known. ``connection`` is its saved row."""
    from core.inference.provider_model_capabilities import catalog_lookup_ids
    from routes import providers

    connection = connection or {}
    if kind == "github_copilot":
        return []
    if kind == "custom" and connection.get("api_type", "chat_completions") != "responses":
        # Only what its owner said it takes: guessing from a name could break every question.
        config = connection.get("reasoning_config") or {}
        if not config.get("enabled"):
            return []
        by_level = config.get("style") in ("reasoning_effort", "reasoning")
        return [OFF, *_USUAL] if by_level else [OFF, "high"]
    saved = providers._model_catalog_cache or providers._read_model_catalog_file() or {}
    catalog = saved.get("providers") or {}
    if kind in _OWN_SERVERS:
        entry = _by_name(providers, catalog, model)
        if entry is not None:
            return _from_catalog(entry, kind)
        return _served.get(_key(connection, model), ([], None))[0]
    space = {"openai_codex": "openai", "qwencloud": "qwen"}.get(kind, kind)
    known = catalog.get(space) or {}
    for name in catalog_lookup_ids(kind, model):
        if isinstance(known.get(name), dict):
            return _from_catalog(known[name], space)
    return []


def connection_usual(kind: str, model: str, connection: dict) -> Optional[str]:
    """Where a model of the owner's own server stands when nobody chose a level."""
    stops_, own = _served.get(_key(connection, model), ([], None))
    return own if kind in _OWN_SERVERS and connection_stops(kind, model, connection) == stops_ else None


def usual(flags: Optional[dict]) -> Optional[str]:
    """The same for a model on this computer."""
    return _own((flags or {}).get("reasoning_effort_default"), stops(flags))


def _own(level: Optional[str], stops_: list[str]) -> Optional[str]:
    level = OFF if level == "none" else level
    return level if level in stops_ else None


def _key(connection: dict, model: str) -> tuple[str, str, str]:
    return str(connection.get("id") or ""), str(connection.get("base_url") or ""), model


async def ask_servers(connections: list[dict], patience: float = 1.5) -> None:
    """Ask the owner's own llama.cpp servers what the model they run can do. Nothing is started by it."""
    from core.inference.external_provider import ExternalProviderClient, _served_reasoning

    async def one(connection: dict) -> None:
        # Without the saved key, like the context window: a server that wants one just says nothing.
        client = await asyncio.to_thread(
            ExternalProviderClient, provider_type = "llama_cpp", base_url = connection["base_url"], api_key = ""
        )
        for model in [name for name in connection.get("models") or [] if isinstance(name, str)][:4]:
            template = await client.served_chat_template(model, autoload = False)
            if template:
                said = await asyncio.to_thread(_served_reasoning, template, model)
                levels = _ordered(said["supported_efforts"]) if said else []
                quiet = [OFF] if said and not said["mandatory"] else []
                # Only on or off, or nothing to choose at all.
                stops_ = [*quiet, *(levels or (["high"] if quiet else []))]
                _served[_key(connection, model)] = stops_, _own(said and said["default_effort"], stops_)

    own = [row for row in connections if row["is_enabled"] and row["provider_type"] == "llama_cpp" and row.get("base_url")]
    if not own:
        return
    asking = [asyncio.create_task(one(row)) for row in own]
    _done, late = await asyncio.wait(asking, timeout = patience)
    for task in late:
        task.cancel()
    # A server that is off or odd is no reason to have no list.
    await asyncio.gather(*asking, return_exceptions = True)


def fit(level: Optional[str], offered: list[str], own: Optional[str] = None) -> Optional[str]:
    """The level that is sent, as the desktop fits it: one the model has, else its own, else the nearest lower one."""
    if level is None or not offered or level in offered:
        return level
    if level == OFF:
        return offered[0]
    if level not in _SCALE:
        return level
    if level == "xhigh" and "max" in offered:
        return "max"
    if own:
        return own
    at = _SCALE.index(level)
    known = [stop for stop in offered if stop != OFF]
    below = [stop for stop in known if _SCALE.index(stop) < at]
    return below[-1] if below else known[0]
