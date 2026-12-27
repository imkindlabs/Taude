# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

"""Background python/terminal calls of a chat: read and stop, scoped to the signed-in account."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Query

from auth.authentication import get_current_subject
from core.inference import tool_tasks
from core.inference.tool_loop_controller import redact_studio_credentials

router = APIRouter()


def _public(task: tool_tasks.ToolTask, lines: int) -> dict:
    data = task.public(lines)
    data["tail"] = redact_studio_credentials(data["tail"])
    data["command"] = redact_studio_credentials(data["command"])
    data["note"] = redact_studio_credentials(data["note"])
    return data


@router.get("/by-label")
async def get_tool_task_by_label(
    thread_id: str = Query(..., min_length = 1, max_length = 128),
    label: str = Query(..., min_length = 1, max_length = 32),
    lines: int = Query(40, ge = 0, le = 400),
    _subject: str = Depends(get_current_subject),
):
    task = tool_tasks.find_task(thread_id, label)
    if task is None:
        raise HTTPException(status_code = 404, detail = "No such background task")
    return _public(task, lines)


def _sites() -> list[dict]:
    from core.inference import websites

    return [
        {"port": site.port, "title": site.title, "thread_id": site.thread, "project_id": site.project}
        for site in websites.current()
        if site.page
    ]


@router.get("/websites")
def get_websites(_subject: str = Depends(get_current_subject)):
    """What is being built on this computer and can be opened: see core/inference/websites.py."""
    return {"sites": _sites()}


@router.get("/by-thread")
def get_running_tool_tasks(
    thread_id: str = Query(..., min_length = 1, max_length = 128),
    _subject: str = Depends(get_current_subject),
):
    """What still runs behind the answers of a chat, newest first, and the websites it serves."""
    tasks = [task for task in tool_tasks.thread_tasks(thread_id) if task.running()]
    return {
        "tasks": [_public(task, 0) for task in reversed(tasks)],
        "sites": [site for site in _sites() if site["thread_id"] == thread_id] if tasks else [],
    }


@router.post("/{task_id}/stop")
async def stop_tool_task(task_id: str, _subject: str = Depends(get_current_subject)):
    task = tool_tasks.get_task(task_id)
    if task is None:
        raise HTTPException(status_code = 404, detail = "No such background task")
    stopped = task.stop("user")
    return {"stopped": stopped, "task": _public(task, 0)}
