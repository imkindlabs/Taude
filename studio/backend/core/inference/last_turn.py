# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Short questions about a chat that has just been answered: what the user may say next, or where it stands.

The question goes behind the very text the model has read, so llama-server has nearly all of it in memory:
it costs a second or two, and the user's next message finds that memory as it was."""

import json
import re
import threading
from dataclasses import dataclass, field
from typing import Any, Optional

from loggers import get_logger

logger = get_logger(__name__)

# Pictures stay in memory with the text, so a chat with large ones is not kept.
_KEPT_CHARS = 8_000_000
_REPLY_CHARS = 60_000

_NOTE = "[Note from the app, not from the user]\n"
_QUESTIONS = {
    "next": (
        _NOTE + "Guess what this user types next. It is shown as a grey suggestion in their message box.\n"
        "- Write it as the user, to you: their language, their tone, 2 to 12 words.\n"
        "- If you asked a question, answer it the way they most likely would. If you left something undone, "
        "ask for that. If you gave them a command to run, assume it worked and ask for what comes after it.\n"
        "- Never write an error message, a name, a number or a fact that is not in this chat.\n"
        "- If they said goodbye, or you only answered a simple question, write NONE.\n"
        "Write only the message or NONE.",
        40,
    ),
}

# The reply is begun for the model, with this for a thought and an opening quotation mark. So it neither
# thinks nor chats, and no setting changes: some templates write those into the very first line, and with
# another one the whole chat would be read again.
_THOUGHT = (
    "If they are done, are only being polite, or asked one simple thing, it is NONE. Otherwise only their "
    "next message, in their words, on one line. I can't promise things for them that I don't know."
)
_BEGUN = {"role": "assistant", "reasoning_content": _THOUGHT, "content": '"'}
_ENDS = ['"', "\n"]

# What the text a model reads is made of; everything else in a request only says how to answer.
_PROMPT_KEYS = ("model", "tools", "chat_template_kwargs", "reasoning_effort")

_SERVERS = 4


@dataclass
class LastTurn:
    """What a model read last, and for which chat. ``asked`` ends a question that is still open."""

    thread_id: str
    payload: dict
    # Bleep's own llama-server, or None for one that somebody else started.
    backend: Any = None
    url: str = ""
    headers: Optional[dict] = None
    asked: threading.Event = field(default_factory = threading.Event)

    def where(self) -> Optional[tuple[str, Optional[dict]]]:
        if self.backend is None:
            return self.url, self.headers
        if not self.backend.is_loaded:
            return None
        return f"{self.backend.base_url}/v1/chat/completions", self.backend._auth_headers


# One per server, as each keeps the text of one chat at hand.
_turns: dict[Any, LastTurn] = {}
# How often in a row a model's guess came to nothing or cost too much; at 2 it is left alone.
_tries: dict[tuple[str, Any], int] = {}
_READ_AGAIN = 6_000
_lock = threading.Lock()


def _remember(server: Any, turn: Optional[LastTurn]) -> None:
    with _lock:
        before = _turns.pop(server, None)
        if turn is not None:
            _turns[server] = turn
            while len(_turns) > _SERVERS:
                _turns.pop(next(iter(_turns)))
    if before is not None:
        before.asked.set()


def _keeps(thread_id: Optional[str], payload: dict) -> bool:
    return bool(thread_id) and _size(payload.get("messages")) <= _KEPT_CHARS


def note(backend: Any, thread_id: Optional[str], payload: dict) -> None:
    """Remember the request that is about to be sent. A question that is still open gives way to it."""
    kept = _keeps(thread_id, payload)
    _remember(id(backend), LastTurn(str(thread_id), payload, backend = backend) if kept else None)


def note_server(url: str, headers: Optional[dict], thread_id: Optional[str], payload: dict) -> None:
    """The same for a llama-server or vLLM that is connected by its address."""
    kept = _keeps(thread_id, payload)
    _remember(url, LastTurn(str(thread_id), payload, url = url, headers = headers) if kept else None)


def _size(value: Any) -> int:
    if isinstance(value, str):
        return len(value)
    if isinstance(value, dict):
        return sum(_size(item) for item in value.values())
    if isinstance(value, (list, tuple)):
        return sum(_size(item) for item in value)
    return 0


def _body(turn: LastTurn, reply: str, thought: str, question: str, room: int) -> Optional[dict]:
    from core.inference.chat_template_helpers import neutralize_control_markup_in_messages

    sent = turn.payload
    messages = list(sent.get("messages") or [])
    if sent.get("continue_final_message") and messages:
        messages.pop()
    if not messages or messages[-1].get("role") == "assistant":
        return None
    answer: dict[str, Any] = {"role": "assistant", "content": reply[:_REPLY_CHARS]}
    if thought:
        answer["reasoning_content"] = thought[:_REPLY_CHARS]
    added = neutralize_control_markup_in_messages(
        [answer, {"role": "user", "content": question}], None, getattr(turn.backend, "markup_profile", None)
    )
    body = {key: sent[key] for key in _PROMPT_KEYS if sent.get(key) is not None}
    body.update(
        messages = [*messages, *added, _BEGUN],
        continue_final_message = True,
        add_generation_prompt = False,
        stop = _ENDS,
        stream = True,
        temperature = 0.2,
        max_tokens = room,
    )
    if body.get("tools"):
        # Left in, or the text before the chat would change and all of it be read again.
        body["tool_choice"] = "none"
    return body


def find(thread_id: str) -> Optional[LastTurn]:
    with _lock:
        return next((turn for turn in _turns.values() if turn.thread_id == thread_id), None)


def give_up(thread_id: str) -> None:
    """Whoever asked is gone."""
    if turn := find(thread_id):
        turn.asked.set()


def ask(kind: str, thread_id: str, reply: str, thought: str = "") -> Optional[str]:
    """The model's short answer, or None where it has none, is busy, or something else came up."""
    import httpx

    from core.inference.llama_cpp import LlamaCppBackend
    from state import active_generations

    turn = find(thread_id)
    if turn is None or not reply.strip() or active_generations.active_thread_ids():
        return None
    where = turn.where()
    question, room = _QUESTIONS[kind]
    body = _body(turn, reply, thought, question, room) if where else None
    if body is None:
        return None
    url, headers = where
    if _tries.get((url, turn.payload.get("model")), 0) >= 2:
        return None
    stop = turn.asked = threading.Event()
    said, timings = "", {}
    try:
        with httpx.Client(trust_env = False) as client:
            with LlamaCppBackend._stream_with_retry(client, url, body, stop, headers = headers) as answer:
                if answer.status_code != 200:
                    logger.info("No %s for a chat: the model's server said %d", kind, answer.status_code)
                    _learn(turn, url, "", {})
                    return None
                for line in answer.iter_lines():
                    if not line.startswith("data: ") or line == "data: [DONE]":
                        continue
                    chunk = json.loads(line[6:])
                    timings = chunk.get("timings") or timings
                    for choice in chunk.get("choices") or []:
                        said += (choice.get("delta") or {}).get("content") or ""
    except Exception as exc:  # noqa: BLE001 - a guess is never worth an error
        logger.debug("No %s for a chat: %s", kind, exc)
        return None
    if stop.is_set():
        return None
    _learn(turn, url, said, timings)
    guess = tidy(said)
    return None if guess and _plain(guess) in _asked_before(turn) else guess


def _plain(text: str) -> str:
    return re.sub(r"[\W_]+", " ", text).strip().casefold()


def _asked_before(turn: LastTurn) -> set[str]:
    """What the user wrote in this chat: nobody needs to be offered their own words again."""
    said = set()
    for message in turn.payload.get("messages") or []:
        content = message.get("content") if message.get("role") == "user" else None
        parts = [content] if isinstance(content, str) else [
            part.get("text") or "" for part in content or [] if isinstance(part, dict)
        ]
        said.update(_plain(part) for part in parts if len(part) < 400)
    return said


def _learn(turn: LastTurn, url: str, said: str, timings: dict) -> None:
    """Stops asking a model for which a guess is not cheap: one that says nothing, or that has to read the
    whole chat again for it."""
    model = (url, turn.payload.get("model"))
    read, kept = timings.get("prompt_n") or 0, timings.get("cache_n") or 0
    reads_again = read > _READ_AGAIN and kept < read
    _tries[model] = 0 if said.strip() and not reads_again else _tries.get(model, 0) + (2 if reads_again else 1)
    if _tries[model] >= 2:
        logger.info("No more guesses from this model: read %d tokens, kept %d, said %d", read, kept, len(said))


_QUOTES = "\"'“”„«»‘’`"


def tidy(said: str) -> Optional[str]:
    """One plain line, or None for a guess that would not help."""
    lines = [line.strip() for line in said.strip().splitlines() if line.strip()]
    if not lines:
        return None
    text = re.sub(r"\s+", " ", lines[0]).strip().strip(_QUOTES).strip()
    # One word is typed sooner than read, except where words are not set apart.
    if text.isascii() and " " not in text:
        return None
    if re.fullmatch(r"\W*none\W*", text, re.IGNORECASE) or not 2 <= len(text) <= 140 or "<" in text:
        return None
    return text
