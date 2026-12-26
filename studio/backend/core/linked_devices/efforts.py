# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Which stops the effort bar has for a model, lowest first. The device shows exactly these, so nobody
picks a level the model does not have."""

from __future__ import annotations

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


def connection_stops(kind: str, model: str) -> list[str]:
    """For a model behind a connection, from the saved catalogue; empty when it is not known."""
    from core.inference.provider_model_capabilities import catalog_lookup_ids
    from routes import providers

    if kind == "github_copilot":
        return []
    catalog = providers._model_catalog_cache or providers._read_model_catalog_file() or {}
    space = {"openai_codex": "openai", "qwencloud": "qwen"}.get(kind, kind)
    known = (catalog.get("providers") or {}).get(space) or {}
    for name in catalog_lookup_ids(kind, model):
        entry = known.get(name)
        if isinstance(entry, dict):
            levels = _ordered(entry.get("efforts"))
            if not entry.get("reasoning") or not levels:
                return []
            return [OFF, *levels] if entry.get("toggle") or "none" in entry["efforts"] else levels
    return []
