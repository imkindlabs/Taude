# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""What a connected model's prompt is made of, for the context popup.

The server that ran the prompt says how large it was as a whole. This remembers the fixed parts of the last prompt a
chat sent (its instructions and tools), so they can be told apart from the conversation. A llama.cpp server counts them
with its own template and tokenizer; for any other the shares are estimated.
"""

from __future__ import annotations

import json
import re
import threading
from collections import OrderedDict
from typing import Any, Optional

from utils.account_context import current_account

CHATS_KEPT = 8
ASK_SECONDS = 10.0
_MEMORY = re.compile(r"<remembered_facts>.*?</remembered_facts>", re.DOTALL)
_lock = threading.Lock()
_sent: "OrderedDict[tuple, dict]" = OrderedDict()


def _key(thread_id: str) -> tuple:
    return current_account().account_id, thread_id


def _text(content: Any) -> str:
    if isinstance(content, str):
        return content
    if not isinstance(content, list):
        return ""
    return "\n".join(str(part.get("text") or "") for part in content if isinstance(part, dict))


def note(client: Any, thread_id: Optional[str], model: str, messages: list, tools: Optional[list]) -> None:
    """Called for every prompt sent. Keeps the parts only: never the conversation."""
    if not thread_id:
        return
    system = "\n\n".join(_text(m.get("content")) for m in messages if m.get("role") in ("system", "developer"))
    found = {
        "system": system,
        "tools": list(tools or []),
        "model": model,
        "client": client if getattr(client, "provider_type", None) == "llama_cpp" else None,
    }
    with _lock:
        key = _key(thread_id)
        before = _sent.get(key)
        # The same instructions and tools were counted already.
        if before and all(before[part] == found[part] for part in ("system", "tools", "model")):
            _sent.move_to_end(key)
            return
        _sent[key] = found
        _sent.move_to_end(key)
        while len(_sent) > CHATS_KEPT:
            _sent.popitem(last = False)


async def _count_there(entry: dict, memory: str) -> tuple[int, int, int]:
    from core.inference.external_provider import _client

    client = entry["client"]
    root = client.base_url.rstrip("/").removesuffix("/v1")

    async def ask(path: str, body: dict) -> dict:
        answer = await _client().post(
            root + path,
            json = {"model": entry["model"], **body},
            headers = client._auth_headers(),
            timeout = ASK_SECONDS,
        )
        answer.raise_for_status()
        return answer.json()

    async def size(text: str) -> int:
        return len((await ask("/tokenize", {"content": text, "parse_special": True}))["tokens"]) if text else 0

    async def prompt(system: str, tools: list) -> int:
        messages = [{"role": "system", "content": system}] if system else []
        body = {"messages": [*messages, {"role": "user", "content": "."}], **({"tools": tools} if tools else {})}
        return await size((await ask("/apply-template", body))["prompt"])

    bare = await prompt("", [])
    system = await prompt(entry["system"], []) if entry["system"] else bare
    whole = await prompt(entry["system"], entry["tools"]) if entry["tools"] else system
    return max(0, system - bare), max(0, whole - system), await size(memory)


def _estimate(text: str) -> int:
    from core.inference.context_window import estimate_messages_tokens_conservative
    return estimate_messages_tokens_conservative([{"content": text}]) if text else 0


async def parts(thread_id: str) -> Optional[dict]:
    with _lock:
        entry = _sent.get(_key(thread_id))
    if entry is None:
        return None
    if "parts" in entry:
        return entry["parts"]
    found = _MEMORY.search(entry["system"])
    memory_text = found[0] if found else ""
    listing = [json.dumps(tool, ensure_ascii = False, default = str) for tool in entry["tools"]]
    names = [str((tool.get("function") or tool).get("name") or "") for tool in entry["tools"]]
    exact = entry["client"] is not None
    if exact:
        try:
            system, tools, memory = await _count_there(entry, memory_text)
        except Exception:  # noqa: BLE001 - an older or busy server: the total stays exact, the shares are estimated
            exact = False
    if not exact:
        system, memory = _estimate(entry["system"]), _estimate(memory_text)
        tools = sum(_estimate(text) for text in listing)
    from_apps = [len(text) for text, name in zip(listing, names) if name.startswith("mcp__")]
    apps = round(tools * sum(from_apps) / max(1, sum(map(len, listing))))
    memory = min(memory, system)
    counted = {
        "exact": exact,
        "system": system - memory,
        "memory": memory,
        "tools": tools - apps,
        "mcp": apps,
        "toolNames": [name for name in names if not name.startswith("mcp__")],
        "mcpNames": [name for name in names if name.startswith("mcp__")],
    }
    if exact or entry["client"] is None:
        entry["parts"] = counted
    return counted
