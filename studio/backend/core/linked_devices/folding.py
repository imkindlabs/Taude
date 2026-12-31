# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A run's stored events as the parts Chat would save for it.

The server keeps every event of a run, and an open Taude window folds them into the saved reply. A
phone may be the only one watching, so the same folding happens here, for showing and for replay."""

from __future__ import annotations

import re
from typing import Any, Optional

from core.scheduled_tasks.scheduler import _ToolSteps

_THINK = re.compile(r"<think>(.*?)(</think>|\Z)", re.DOTALL)
_OUTPUT_LIMIT = 200_000


class RunFold(_ToolSteps):
    """Feed it stored events in order; ``content()`` is the reply so far."""

    def __init__(self) -> None:
        super().__init__()
        self.seq = 0
        self.status = ""
        self.model: Optional[str] = None
        self.usage: Optional[dict] = None
        self.timings: Optional[dict] = None
        self.context: Optional[dict] = None
        self.progress: Optional[dict] = None
        self.error: Optional[str] = None
        self.finish: Optional[str] = None
        self.started_at: Optional[int] = None
        self.last_at: Optional[int] = None

    def feed(self, event: dict) -> None:
        self.seq = max(self.seq, int(event.get("seq") or 0))
        payload = event.get("payload")
        if event.get("type") != "chunk" or not isinstance(payload, dict):
            return
        at = event.get("createdAt")
        if isinstance(at, int):
            self.started_at = self.started_at or at
            self.last_at = at
        kind = payload.get("type")
        if isinstance(kind, str):
            self._control(kind, payload)
        nested = payload.get("_toolEvent")
        if isinstance(nested, dict):
            self._control(str(nested.get("type")), nested)
        if isinstance(payload.get("model"), str) and payload["model"]:
            self.model = payload["model"]
        for key in ("usage", "timings"):
            if isinstance(payload.get(key), dict):
                setattr(self, key, payload[key])
        error = payload.get("error")
        if error:
            self.error = str(error.get("message") if isinstance(error, dict) else error)
        for choice in payload.get("choices") or []:
            if not isinstance(choice, dict):
                continue
            delta = choice.get("delta")
            if isinstance(delta, dict):
                self.status = ""
                self.progress = None
                self._delta(delta)
            if choice.get("finish_reason"):
                self.finish = str(choice["finish_reason"])
                self._round = []

    def _control(self, kind: str, event: dict) -> None:
        if kind == "tool_status":
            self.status = str(event.get("content") or "")
        elif kind == "admission_status":
            self.status = "Waiting for the model" if event.get("state") == "waiting" else ""
        elif kind == "context_usage":
            self.context = {k: v for k, v in event.items() if k != "type"}
        elif kind == "generation_progress":
            self.progress = {k: v for k, v in event.items() if k != "type"}
        elif kind == "tool_output":
            self._output(event)
        elif kind == "tool_approved":
            call = self._active.get(event.get("tool_call_id"))
            if call is not None:
                call.pop("toolApprovalId", None)
        elif kind == "tool_start":
            self._start(event)
            call = self._active.get(event.get("tool_call_id"))
            if call is not None:
                self._ask(call, event)
        elif kind == "tool_end":
            call = self._active.get(event.get("tool_call_id"))
            if call is not None:
                call.pop("toolApprovalId", None)
                call.pop("live", None)
            self._tool_event(event)
        elif kind.startswith("tool_"):
            self._tool_event(event)

    @staticmethod
    def _ask(call: dict, event: dict) -> None:
        if event.get("awaiting_confirmation") and event.get("approval_id"):
            call["toolApprovalId"] = event["approval_id"]
            if isinstance(event.get("sandbox_paths"), dict):
                call["sandboxPaths"] = event["sandbox_paths"]
        else:
            call.pop("toolApprovalId", None)

    def _output(self, event: dict) -> None:
        call = self._active.get(event.get("tool_call_id"))
        text = event.get("text") or event.get("output") or event.get("content")
        if call is None or not isinstance(text, str):
            return
        so_far = "" if event.get("replace") else str(call.get("live") or "")
        call["live"] = (so_far + text)[-_OUTPUT_LIMIT:]

    def content(self) -> list[dict]:
        """The saved parts plus what is still being written, thinking tags split out."""
        parts = [dict(part) for part in self.parts]
        if self.reasoning.strip():
            parts.append({"type": "reasoning", "text": self.reasoning})
        if self.text.strip():
            parts.append({"type": "text", "text": self.text})
        return split_thinking(parts)


def split_thinking(parts: list[dict]) -> list[dict]:
    out: list[dict] = []
    for part in parts:
        text = part.get("text")
        if part.get("type") != "text" or not isinstance(text, str) or "<think>" not in text:
            out.append(part)
            continue
        cursor = 0
        for found in _THINK.finditer(text):
            before = text[cursor : found.start()]
            if before.strip():
                out.append({"type": "text", "text": before})
            if found.group(1).strip():
                out.append({"type": "reasoning", "text": found.group(1)})
            cursor = found.end()
        if text[cursor:].strip():
            out.append({"type": "text", "text": text[cursor:]})
    return out


def fold_run(run_id: str) -> RunFold:
    from storage import chat_generation_runs_db as runs

    fold = RunFold()
    while events := runs.list_events(run_id, fold.seq):
        for event in events:
            fold.feed(event)
    return fold


def is_unsaved(message: dict) -> Optional[str]:
    """The run a reply still has to be folded from, or None when what is saved is the whole reply."""
    metadata = message.get("metadata")
    if not isinstance(metadata, dict) or metadata.get("serverManaged") is not True:
        return None
    if metadata.get("generationSettled") is True:
        return None
    run_id = metadata.get("generationRunId")
    return run_id if isinstance(run_id, str) else None


def with_folded(messages: list[dict]) -> list[dict]:
    """``messages`` with every reply nobody has saved yet filled in from its run."""
    out = []
    for message in messages:
        run_id = is_unsaved(message)
        if run_id is None:
            out.append(message)
            continue
        fold = fold_run(run_id)
        content: Any = fold.content() or message.get("content")
        out.append({**message, "content": content})
    return out
