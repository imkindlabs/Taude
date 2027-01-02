# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The web pages a model may open without asking: what its own search listed, and what the person wrote.

An address the model puts together itself can carry what it read here to whoever owns that address, so it asks."""

import json
import re
from typing import Any, Iterable, Optional

_LISTED = re.compile(r"^URL: (https?://\S+)", re.MULTILINE | re.IGNORECASE)
_WRITTEN = re.compile(r"https?://[^\s<>\"'`]+", re.IGNORECASE)


def _plain(url: str) -> str:
    """One spelling for an address, however a sentence ended after it. Path and query stay exact."""
    url = url.strip().split("#", 1)[0].rstrip(".,;:!?*_")
    while url.endswith(")") and url.count("(") < url.count(")"):
        url = url[:-1]
    scheme, _, rest = url.partition("://")
    host, slash, path = rest.partition("/")
    return f"{scheme.lower()}://{host.lower()}{slash}{path}".rstrip("/")


def _text(content: Any) -> str:
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        return "\n".join(p["text"] for p in content if isinstance(p, dict) and isinstance(p.get("text"), str))
    return ""


def _searches(message: dict) -> Iterable[str]:
    """The ids of the calls that searched. One that opened a page brought back that page's own words."""
    for call in message.get("tool_calls") or []:
        function = (call.get("function") if isinstance(call, dict) else None) or {}
        if function.get("name") != "web_search":
            continue
        arguments = function.get("arguments")
        if isinstance(arguments, str):
            try:
                arguments = json.loads(arguments)
            except ValueError:
                continue
        if isinstance(arguments, dict) and not str(arguments.get("url") or "").strip():
            yield call.get("id")


def opens_known_page(name: str, arguments: Any, conversation: Optional[Iterable[Any]]) -> bool:
    url = str(arguments.get("url") or "").strip() if isinstance(arguments, dict) else ""
    if name != "web_search" or not url or conversation is None:
        return False
    from core.inference.cloud_compaction import SUMMARY_BLOCK_HEADER

    wanted = _plain(url)
    searched: set = set()
    for message in conversation:
        if not isinstance(message, dict):
            continue
        role, text = message.get("role"), _text(message.get("content"))
        if role == "assistant":
            searched.update(_searches(message))
        # A summary stands where the person's words stood, but a model wrote it.
        elif role == "user" and not text.startswith(SUMMARY_BLOCK_HEADER):
            if any(_plain(one) == wanted for one in _WRITTEN.findall(text)):
                return True
        elif role == "tool" and message.get("tool_call_id") in searched:
            if any(_plain(one) == wanted for one in _LISTED.findall(text)):
                return True
    return False
