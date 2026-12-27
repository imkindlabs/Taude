# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""A guess at the user's next message: see core/inference/last_turn.py."""

import asyncio
from typing import Annotated, Optional

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, Field

from auth.authentication import get_current_subject
from core.inference import last_turn
from storage import studio_db

router = APIRouter()


class Question(BaseModel):
    thread_id: Annotated[str, Field(min_length = 1, max_length = 200)]
    reply: Annotated[str, Field(max_length = 400_000)]
    thought: Annotated[str, Field(max_length = 2_000_000)] = ""


class Answer(BaseModel):
    text: Optional[str] = None


@router.post("/next-message", response_model = Answer)
async def next_message(body: Question, request: Request, _subject: str = Depends(get_current_subject)) -> Answer:
    # The chat has to be one of this account's own.
    if await asyncio.to_thread(studio_db.get_chat_thread, body.thread_id) is None:
        return Answer()
    work = asyncio.create_task(asyncio.to_thread(last_turn.ask, "next", body.thread_id, body.reply, body.thought))
    while not work.done():
        await asyncio.wait({work}, timeout = 0.25)
        if not work.done() and await request.is_disconnected():
            last_turn.give_up(body.thread_id)
            return Answer()
    return Answer(text = work.result())
