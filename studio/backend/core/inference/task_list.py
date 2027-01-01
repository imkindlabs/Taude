# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

"""The to-do list of a task. The model writes its steps once and then only says that it moves on; the
list itself is kept here, and every result tells the model and the chat how it stands now."""

from __future__ import annotations

import re
import threading
from collections import OrderedDict

TOOL_NAME = "update_todos"
STATUSES = ("pending", "in_progress", "completed")
MAX_ITEMS = 20
MAX_STEP_CHARS = 200
UPDATED = "Task list updated:"
ALL_DONE = "All steps are done."

_MARKS = {"pending": " ", "in_progress": ">", "completed": "x"}
_LINE = re.compile(r"^\d+\. \[([ >x])\] (.+)$", re.M)
# One list per chat. A chat whose list is gone (a restart, very many chats) sends it again.
_MAX_KEPT = 256
_kept: OrderedDict[str, list[list[str]]] = OrderedDict()
_lock = threading.Lock()

TOOL = {
    "type": "function",
    "function": {
        "name": TOOL_NAME,
        "description": (
            "Show the user your plan as a to-do list in the chat and keep it current while you "
            "work. Use it for every request that takes three or more actions. Send it together "
            "with the first of them: `goal` and all `todos` in order. Each time you begin the "
            "next step, call this tool with only next=true, along with the first action of that "
            "step. Send `todos` again only when the plan itself changes. The last step is ticked "
            "off for you when you finish your response. Do not write the list in your text as "
            "well, and do not use this tool for a question or a single action."
        ),
        "parameters": {
            "type": "object",
            "properties": {
                "goal": {
                    "type": "string",
                    "description": "One short sentence that tells the user what you are about to do.",
                },
                "todos": {
                    "type": "array",
                    "maxItems": MAX_ITEMS,
                    "description": "The whole list, in order. The first step starts by itself.",
                    "items": {
                        "type": "object",
                        "properties": {
                            "step": {
                                "type": "string",
                                "description": "Begins with a verb, at most eight words.",
                            },
                            "status": {"type": "string", "enum": list(STATUSES)},
                        },
                        "required": ["step"],
                    },
                },
                "next": {
                    "type": "boolean",
                    "description": "The current step is done; start the one after it.",
                },
                "done": {
                    "type": "array",
                    "items": {"type": "integer"},
                    "description": "Numbers of steps that are done, when it was not in order.",
                },
                "start": {
                    "type": "integer",
                    "description": "Number of the step to work on now, when it is not the next one.",
                },
            },
        },
    },
}


def moves_on(name: str, arguments: object) -> bool:
    """Saying "next" twice is two steps, not the same call again."""
    return name == TOOL_NAME and isinstance(arguments, dict) and not arguments.get("todos")


def _read(todos: object) -> list[list[str]] | str:
    if not isinstance(todos, list) or not todos:
        return "Error: update_todos needs a non-empty todos list."
    if len(todos) > MAX_ITEMS:
        return f"Error: keep the list to {MAX_ITEMS} steps or fewer."
    steps: list[list[str]] = []
    for item in todos:
        step = item.get("step") if isinstance(item, dict) else item
        status = item.get("status") or "pending" if isinstance(item, dict) else "pending"
        if not isinstance(step, str) or not step.strip():
            return "Error: every todo needs a non-empty step."
        if status not in STATUSES:
            return f"Error: status must be one of {', '.join(STATUSES)}."
        steps.append([" ".join(step.split())[:MAX_STEP_CHARS], status])
    return steps


def _first(steps: list[list[str]], status: str) -> int:
    return next((at for at, (_, now) in enumerate(steps) if now == status), -1)


def _begin(steps: list[list[str]], at: int) -> None:
    """One step at a time: whatever else was at work waits again."""
    for step in steps:
        if step[1] == "in_progress":
            step[1] = "pending"
    steps[at][1] = "in_progress"


def _move(steps: list[list[str]], arguments: dict) -> str | None:
    done, start = arguments.get("done"), arguments.get("start")
    numbers = done if isinstance(done, list) else [] if done is None else [done]
    for number in [*numbers, *([] if start is None else [start])]:
        if not isinstance(number, int) or isinstance(number, bool) or not 1 <= number <= len(steps):
            return f"Error: there is no step {number}. The list has {len(steps)} steps."
    if arguments.get("next"):
        if all(status == "completed" for _, status in steps):
            return f"Error: {ALL_DONE} Send todos for new work, or finish your response."
        if (at := _first(steps, "in_progress")) >= 0:
            steps[at][1] = "completed"
    for number in numbers:
        steps[number - 1][1] = "completed"
    if start is not None:
        _begin(steps, start - 1)
    return None


def execute(arguments: dict, chat: str | None = None) -> str:
    arguments = arguments if isinstance(arguments, dict) else {}
    moving = moves_on(TOOL_NAME, arguments) and any(
        arguments.get(key) is not None for key in ("next", "done", "start")
    )
    with _lock:
        if moving:
            kept = _kept.get(chat or "")
            if not kept:
                return "Error: this chat has no list yet. Send todos with every step."
            steps = [list(step) for step in kept]
            if error := _move(steps, arguments):
                return error
        else:
            steps = _read(arguments.get("todos"))
            if isinstance(steps, str):
                return steps
            if (at := _first(steps, "in_progress")) >= 0:
                _begin(steps, at)
        if _first(steps, "in_progress") < 0 and (at := _first(steps, "pending")) >= 0:
            steps[at][1] = "in_progress"
        if chat:
            _kept[chat] = steps
            _kept.move_to_end(chat)
            while len(_kept) > _MAX_KEPT:
                _kept.popitem(last = False)
    return _told(steps)


def _told(steps: list[list[str]]) -> str:
    done = sum(status == "completed" for _, status in steps)
    at = _first(steps, "in_progress")
    summary = f"{UPDATED} {done} of {len(steps)} done."
    summary += f" Working on: {steps[at][0]}." if at >= 0 else f" {ALL_DONE}"
    lines = [f"{n}. [{_MARKS[status]}] {step}" for n, (step, status) in enumerate(steps, 1)]
    return "\n".join([summary, *lines])


def read_result(text: str) -> list[dict[str, str]]:
    """The list as a result tells it: for the phone, which never sees the calls before."""
    if not text.startswith(UPDATED):
        return []
    status = {mark: name for name, mark in _MARKS.items()}
    return [{"step": step, "status": status[mark]} for mark, step in _LINE.findall(text)]
