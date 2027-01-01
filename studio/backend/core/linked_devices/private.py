# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Private chats of a phone. They live in this process and nowhere else: no row, no event and no file is
written for them, and they are gone when the phone leaves them, when it was away for long, or when Taude closes."""

from __future__ import annotations

import asyncio
import json
import threading
import time
import uuid
from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from typing import Any, Optional

from core.linked_devices import overview, turns, view
from core.linked_devices.folding import RunFold
from loggers import get_logger
from state import run_subscribers

logger = get_logger(__name__)

PREFIX = "private-"
# How long a chat waits for a phone that lost the line or was put away.
KEEP_SECONDS = 30 * 60
MOST = 6
_LET_GO_SECONDS = 5
# Nothing that writes files, starts programs or outlives the chat.
_SAFE = {"codeToolsEnabled": False, "fullAccess": False}


@dataclass
class _Run:
    id: str
    answer: str
    cancel: threading.Event = field(default_factory = threading.Event)
    task: Optional[asyncio.Task] = None


@dataclass
class Chat:
    thread: dict
    device_id: str
    messages: list[dict] = field(default_factory = list)
    folds: dict[str, RunFold] = field(default_factory = dict)
    run: Optional[_Run] = None
    followers: int = 0
    ending: Optional[asyncio.TimerHandle] = None
    wake: asyncio.Event = field(default_factory = asyncio.Event)

    @property
    def id(self) -> str:
        return self.thread["id"]

    def changed(self) -> None:
        """Wakes everybody who follows; each waits on the event that is current when it starts to wait."""
        woken, self.wake = self.wake, asyncio.Event()
        woken.set()


_chats: dict[str, Chat] = {}


def is_private(thread_id: Optional[str]) -> bool:
    return bool(thread_id) and str(thread_id).startswith(PREFIX)


def _gone() -> turns.TurnRefused:
    return turns.TurnRefused("no_chat", "This private chat has ended.", 404)


def get(thread_id: str, device_id: str) -> Chat:
    """The chat, for the phone it belongs to. For any other it does not exist."""
    chat = _chats.get(thread_id)
    if chat is None or chat.device_id != device_id:
        raise _gone()
    return chat


def message(chat: Chat, message_id: str) -> dict:
    found = next((m for m in chat.messages if m["id"] == message_id), None)
    if found is None:
        raise turns.TurnRefused("no_message", "This message no longer exists.", 404)
    return _filled(chat, found)


def end(chat: Chat) -> None:
    if _chats.pop(chat.id, None) is None:
        return
    _stop(chat)
    if chat.ending is not None:
        chat.ending.cancel()
    chat.messages.clear()
    chat.folds.clear()
    chat.changed()


def end_all(device_id: Optional[str] = None) -> None:
    for chat in [c for c in _chats.values() if device_id is None or c.device_id == device_id]:
        end(chat)


def _stop(chat: Chat) -> None:
    run = chat.run
    if run is None:
        return
    run.cancel.set()
    if run.task is not None:
        # The model looks at the flag by itself; one that is stuck is let go of.
        asyncio.get_running_loop().call_later(_LET_GO_SECONDS, run.task.cancel)


def stop(run_id: str, device_id: str) -> bool:
    """Whether this run is one of the phone's private ones; if so it stops."""
    for chat in _chats.values():
        if chat.device_id == device_id and chat.run is not None and chat.run.id == run_id:
            _stop(chat)
            return True
    return False


def _wait_for_the_phone(chat: Chat) -> None:
    if chat.ending is not None:
        chat.ending.cancel()
        chat.ending = None
    if chat.followers == 0 and chat.id in _chats:
        chat.ending = asyncio.get_running_loop().call_later(KEEP_SECONDS, end, chat)


def _filled(chat: Chat, saved: dict) -> dict:
    fold = chat.folds.get(saved["id"])
    return saved if fold is None else {**saved, "content": fold.content()}


def _views(chat: Chat) -> list[dict]:
    out = []
    for saved in chat.messages:
        running = chat.run is not None and saved["id"] == chat.run.answer
        shown = view.message_view(
            _filled(chat, saved), fold = chat.folds.get(saved["id"]), running = running
        )
        if running:
            shown["run"] = chat.run.id
        out.append(shown)
    return out


def head(chat: Chat) -> dict:
    return {**overview.thread_head(chat.thread, None), "private": True}


def settings_of(chat: Chat) -> dict:
    return turns._settings(chat.thread, None)


def change(chat: Chat, *, title: Optional[str], settings: dict) -> dict:
    if title:
        chat.thread["title"] = title
    chat.thread["settings"] = {**chat.thread["settings"], **settings, **_SAFE}
    chat.changed()
    return head(chat)


async def start_turn(
    turn: turns.Turn, app: Any, subject: str, *, device_id: str, level: str, timezone: str
) -> dict:
    now = turns.now_ms()
    if turn.connectors:
        await asyncio.to_thread(
            lambda: turns.check_connectors(turn.connectors, turns._settings({}, None), level)
        )
    if turn.projectId:
        raise turns.TurnRefused("private_project", "Private chats can't be used in a project.", 400)
    if turn.threadId:
        chat = get(turn.threadId, device_id)
        if chat.run is not None:
            if chat.run.id == turn.runId:
                return _started(chat, turn.messageId, turn.runId)
            raise turns.TurnRefused("busy", "Wait for the current response to finish.")
    else:
        thread_id = f"{PREFIX}{uuid.uuid5(uuid.NAMESPACE_OID, f'bleep:{turn.messageId}')}"
        chat = _chats.get(thread_id) or Chat(
            {
                "id": thread_id, "title": turns.title_from(turn.text), "modelType": "base",
                "modelId": turn.model or "", "projectId": None, "archived": False,
                "createdAt": now, "updatedAt": now, "settings": dict(_SAFE),
            },
            device_id,
        )
    if any(m["id"] == turn.messageId for m in chat.messages):
        return _started(chat, turn.messageId, turn.runId)
    attachments = turns._saved_attachments(turn)
    text = turn.text.strip()
    if not text and not attachments:
        raise turns.TurnRefused("empty", "The message is empty.", 400)
    before = _before(chat, turn)
    older = next((m for m in chat.messages if m["id"] == turn.replaces), None)
    if older is not None and older["role"] == "user":
        attachments = [*older["attachments"], *attachments]
    question = {
        "id": turn.messageId, "threadId": chat.id, "parentId": before[-1]["id"] if before else None,
        "role": "user", "content": [{"type": "text", "text": text}] if text else [],
        "attachments": attachments, "metadata": {"spoken": True} if turn.spoken else {}, "createdAt": now,
    }
    return await _answer(
        chat, turn, [*before, question], app, subject, level = level, timezone = timezone
    )


def _before(chat: Chat, turn: turns.Turn) -> list[dict]:
    """What stays above the new message. A private chat has no other branches: what is replaced is gone."""
    if turn.parentId is None:
        return list(chat.messages)
    if not turn.parentId:
        return []
    for index, saved in enumerate(chat.messages):
        if saved["id"] == turn.parentId:
            return chat.messages[: index + 1]
    raise turns.TurnRefused("no_message", "This message no longer exists.", 404)


async def answer_again(
    turn: turns.Turn, chat: Chat, message_id: str, app: Any, subject: str, *, level: str, timezone: str
) -> dict:
    if chat.run is not None:
        raise turns.TurnRefused("busy", "Wait for the current response to finish.")
    for index, saved in enumerate(chat.messages):
        if saved["id"] == message_id and saved["role"] == "user":
            return await _answer(
                chat, turn, chat.messages[: index + 1], app, subject, level = level, timezone = timezone
            )
    raise turns.TurnRefused("no_message", "This message no longer exists.", 404)


def _started(chat: Chat, message_id: str, run_id: str) -> dict:
    return {"threadId": chat.id, "messageId": message_id, "runId": run_id, "answerId": _answer_id(run_id)}


def _answer_id(run_id: str) -> str:
    return str(uuid.uuid5(uuid.NAMESPACE_OID, f"bleep:{run_id}"))


async def _answer(
    chat: Chat, turn: turns.Turn, messages: list[dict], app: Any, subject: str, *, level: str,
    timezone: str,
) -> dict:
    """Nothing of the chat changes before the model is known to take the message."""
    thread = {**chat.thread, "settings": {**chat.thread["settings"], **turns.chosen_settings(turn), **_SAFE}}
    if turn.model:
        thread["modelId"] = turn.model
    question = messages[-1]
    # Without the thread's name: that check would look for a saved chat.
    asked = turn.model_copy(update = {"threadId": None, "model": turn.model or _connection(thread)})

    def built() -> dict:
        turns.check_model(asked)
        fields = turns.build_payload(
            asked, thread, [_filled(chat, m) for m in messages], question["id"],
            timezone = timezone, level = level,
        )
        # What a private chat runs ends with it, and no file history is kept for its messages.
        if fields.get("background_tool_calls"):
            fields["background_tool_calls"] = False
        fields.pop("user_message_id", None)
        return fields

    payload = await asyncio.to_thread(built)
    # The same message can come twice over a bad line, and the first may have been quicker.
    twin = _chats.get(chat.id)
    if twin is not None and twin is not chat:
        return _started(twin, question["id"], turn.runId)
    if chat.run is not None or (chat.messages and chat.id not in _chats):
        raise turns.TurnRefused("busy", "Wait for the current response to finish.")
    run = _Run(turn.runId, _answer_id(turn.runId))
    kept = {m["id"] for m in messages}
    chat.folds = {key: fold for key, fold in chat.folds.items() if key in kept}
    chat.folds[run.answer] = RunFold()
    chat.messages = [
        *messages,
        {
            "id": run.answer, "threadId": chat.id, "parentId": question["id"], "role": "assistant",
            "content": [], "attachments": [], "metadata": {}, "createdAt": turns.now_ms(),
        },
    ]
    chat.thread = {**thread, "updatedAt": turns.now_ms()}
    chat.run = run
    if chat.id not in _chats:
        mine = [c for c in _chats.values() if c.device_id == chat.device_id]
        for old in mine[: max(0, len(mine) - MOST + 1)]:
            end(old)
        _chats[chat.id] = chat
        _wait_for_the_phone(chat)
    run.task = asyncio.create_task(_write(chat, run, payload, app, subject, timezone))
    run.task.add_done_callback(lambda task: _settle(chat, run, task))
    chat.changed()
    return _started(chat, question["id"], turn.runId)


def _connection(thread: dict) -> Optional[str]:
    from routes.inference import _connection_model_ref

    return thread["modelId"] if _connection_model_ref(thread.get("modelId") or "") else None


async def _write(chat: Chat, run: _Run, payload: dict, app: Any, subject: str, timezone: str) -> None:
    from core.inference.chat_generation_runs import _background_request, _exception_text
    from core.inference.llama_keepwarm import InferenceActivityReservation
    from core.inference.sse import SSEDecoder
    from models.inference import ChatCompletionRequest
    from utils.current_date_prompt_settings import CURRENT_DATE_TIMEZONE_HEADER
    from routes.inference import produce_openai_chat_completions

    fold = chat.folds[run.answer]
    activity = InferenceActivityReservation()
    activity.reserve()
    scope: Optional[dict] = None
    stream: Any = None
    problem: Optional[str] = None
    done = False
    seq = 0
    try:
        await activity.start(run.cancel)
        if run.cancel.is_set():
            return
        request = _background_request(
            app, run.id, run.cancel, {CURRENT_DATE_TIMEZONE_HEADER: timezone},
            external = bool(payload.get("provider_id")), use_chat_model = True,
        )
        scope = request.scope
        response = await produce_openai_chat_completions(
            ChatCompletionRequest.model_validate(payload), request, subject,
            cancel_on_disconnect = False,
        )
        if int(getattr(response, "status_code", 200)) >= 400:
            raise RuntimeError("The model didn't respond.")
        stream = getattr(response, "body_iterator", None)
        if stream is None:
            raise RuntimeError("The model didn't respond.")
        decoder = SSEDecoder()

        def take(texts: list[str]) -> bool:
            nonlocal seq
            for text in texts:
                if text.strip() == "[DONE]":
                    return True
                chunk = _read(text)
                if chunk is not None:
                    seq += 1
                    fold.feed(
                        {"seq": seq, "type": "chunk", "payload": chunk, "createdAt": turns.now_ms()}
                    )
            return False

        async for raw in stream:
            done = take(decoder.feed(raw))
            chat.changed()
            if done or run.cancel.is_set():
                break
        else:
            done = take(decoder.flush())
    except asyncio.CancelledError:
        run.cancel.set()
        raise
    except Exception as error:  # noqa: BLE001 - whatever went wrong is told in the chat
        problem = _exception_text(error)[:600] or "The model didn't respond."
        logger.warning("linked_devices.private_answer_failed", error = type(error).__name__)
    finally:
        close = getattr(stream, "aclose", None)
        if close is not None:
            try:
                await close()
            except Exception:  # noqa: BLE001 - the answer is over either way
                pass
        activity.finish(scope)
        _finish(chat, run, fold, problem, done)


def _read(text: str) -> Optional[dict]:
    try:
        chunk = json.loads(text)
    except ValueError:
        return None
    return chunk if isinstance(chunk, dict) else None


def _settle(chat: Chat, run: _Run, task: asyncio.Task) -> None:
    """However the work ended, nobody is left waiting for an answer that will not come."""
    error = None if task.cancelled() else task.exception()
    if error is not None:
        logger.error("linked_devices.private_answer_broke", error = type(error).__name__)
    if chat.run is run and run.answer in chat.folds:
        _finish(chat, run, chat.folds[run.answer], "The model didn't respond.", False)
    elif chat.run is run:
        chat.run = None


def _finish(chat: Chat, run: _Run, fold: RunFold, problem: Optional[str], done: bool) -> None:
    if chat.run is run:
        chat.run = None
    saved = next((m for m in chat.messages if m["id"] == run.answer), None)
    if saved is not None:
        if run.cancel.is_set() and fold.error is None and problem is None:
            saved["metadata"] = {"incomplete": {"reason": "cancelled"}}
        elif problem or fold.error or not (done or fold.finish):
            fold.error = fold.error or problem or "The response was interrupted."
            saved["metadata"] = {"generationStatus": "failed"}
        elif fold.finish == "length":
            saved["metadata"] = {"incomplete": {"reason": "length"}}
    chat.changed()


async def follow(chat: Chat, device_id: str, beat: float = overview._ALIVE_EVERY_SECONDS) -> AsyncIterator[bytes]:
    """The same lines a kept chat has, so the phone needs to know only one kind."""
    follower = f"device:{device_id}:{run_subscribers.new_follower_token()}"
    chat.followers += 1
    _wait_for_the_phone(chat)
    shown: dict[str, dict] = {}
    order: list[str] = []
    before: Optional[dict] = None
    run_id: Optional[str] = None
    spoke = time.monotonic()
    try:
        while True:
            wake = chat.wake
            if chat.id not in _chats:
                yield overview.line({"op": "deleted"})
                return
            messages, now = _views(chat), head(chat)
            running = chat.run.id if chat.run else None
            if running != run_id and run_id is not None:
                run_subscribers.subscriber_departed(run_id, follower, "owner")
            run_id = running
            if run_id is not None:
                run_subscribers.mark_subscriber_seen(run_id, follower, "owner")
            ops: list[dict] = []
            if before is None:
                ops.append(
                    {"op": "thread", "thread": now, "messages": messages, "more": False,
                     "run": run_id, "queue": []}
                )
            else:
                if now != before:
                    ops.append({"op": "head", "thread": now})
                for one in messages:
                    old = shown.get(one["id"])
                    ops += [{"op": "message", "message": one}] if old is None else view.changes(old, one)
                if [m["id"] for m in messages] != order:
                    ops.append({"op": "order", "ids": [m["id"] for m in messages]})
            shown, order, before = {m["id"]: m for m in messages}, [m["id"] for m in messages], now
            for op in ops:
                spoke = time.monotonic()
                yield overview.line(op)
            # A little apart, so a fast model does not become a message per word.
            await asyncio.sleep(0.05)
            try:
                await asyncio.wait_for(wake.wait(), beat)
            except asyncio.TimeoutError:
                pass
            if time.monotonic() - spoke >= beat:
                spoke = time.monotonic()
                yield overview.line({"op": "alive"})
    finally:
        chat.followers -= 1
        if run_id is not None:
            run_subscribers.subscriber_departed(run_id, follower, "owner")
        _wait_for_the_phone(chat)


def keep(chat: Chat) -> dict:
    """The person wants it after all: it becomes a normal chat, under a new name, and the private one ends."""
    from storage import studio_db

    if chat.run is not None:
        raise turns.TurnRefused("busy", "Wait for the current response to finish.")
    now = turns.now_ms()
    settings = {k: v for k, v in chat.thread["settings"].items() if k not in _SAFE}
    new_id = str(uuid.uuid4())
    names = {m["id"]: str(uuid.uuid4()) for m in chat.messages}
    studio_db.upsert_chat_thread(
        {**{k: v for k, v in chat.thread.items() if k != "settings"}, "id": new_id, "updatedAt": now}
    )
    try:
        for index, saved in enumerate(chat.messages):
            studio_db.upsert_chat_message(
                {
                    **_filled(chat, saved),
                    "id": names[saved["id"]],
                    "threadId": new_id,
                    "parentId": names.get(saved.get("parentId") or ""),
                    "metadata": {**(saved.get("metadata") or {}), **_numbers(chat.folds.get(saved["id"])), "device": True},
                    "createdAt": int(saved["createdAt"]) + index,
                }
            )
    except Exception:
        # Half a chat is worse than none: the private one is still whole.
        studio_db.delete_chat_threads([new_id])
        raise
    return {"threadId": new_id, "title": chat.thread["title"], "settings": settings}


def _numbers(fold: Optional[RunFold]) -> dict:
    if fold is None:
        return {}
    timings, used, context = fold.timings or {}, fold.usage or {}, fold.context or {}
    took = fold.last_at - fold.started_at if fold.started_at and fold.last_at else None
    timing = {
        "tokensPerSecond": timings.get("predicted_per_second"),
        "tokenCount": used.get("completion_tokens"),
        "totalStreamTime": took,
    }
    out: dict[str, Any] = {"timing": {k: v for k, v in timing.items() if v is not None}}
    size = context.get("context_tokens") or used.get("total_tokens")
    if size:
        out["contextUsage"] = {"contextTokens": size}
    if fold.model:
        out["responseDetails"] = {"modelId": fold.model}
    return out
