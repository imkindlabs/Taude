# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Short questions about a chat that has just been answered: what the user may say next, or where it stands.

The question goes behind the very text the model has read, so llama-server has nearly all of it in memory:
it costs a second or two, and the user's next message finds that memory as it was."""

import json
import re
import threading
import time
from dataclasses import dataclass, field
from typing import Any, Optional

from loggers import get_logger

logger = get_logger(__name__)

# Pictures stay in memory with the text, so a chat with large ones is not kept.
_KEPT_CHARS = 8_000_000
_REPLY_CHARS = 60_000

_NOTE = "[Note from the app, not from the user]\n"


@dataclass(frozen = True)
class Question:
    """``thought`` and ``start`` begin the reply for the model. So it neither thinks nor chats, and no
    setting changes: some templates write those into the very first line, and with another one the whole
    chat would be read again."""

    text: str
    thought: str
    start: str
    ends: tuple[str, ...]
    room: int


_QUESTIONS = {
    "next": Question(
        _NOTE + "Guess what this user types next. It is shown as a grey suggestion in their message box.\n"
        "- Write it as the user, to you: their language, their tone, 2 to 12 words.\n"
        "- If you asked a question, answer it the way they most likely would. If you left something undone, "
        "ask for that. If you gave them a command to run, assume it worked and ask for what comes after it.\n"
        "- Never write an error message, a name, a number or a fact that is not in this chat.\n"
        "- If they said goodbye, or you only answered a simple question, write NONE.\n"
        "Write only the message or NONE.",
        "If they are done, are only being polite, or asked one simple thing, it is NONE. Otherwise only their "
        "next message, in their words, on one line. I can't promise things for them that I don't know.",
        '"',
        ('"', "\n"),
        40,
    ),
    "recap": Question(
        _NOTE + "The user was away and comes back to this chat now. Remind them where it stands.\n"
        "- One or two short sentences, at most 35 words, in the language they write in.\n"
        "- First what they wanted and what is done or found. Then the one thing that comes next, or what you "
        "need from them.\n"
        "- Say plainly if something failed or was not checked. Use only what is in this chat.\n"
        "- No greeting, no list, no headline, no markdown.\n"
        "Write only the reminder.",
        "One line: what they wanted, where it stands, what comes next. In their language, nothing made up.",
        # A quotation mark would make it quote them.
        "→",
        ("\n",),
        110,
    ),
}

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
# So much read with next to nothing kept means that the first line changed.
_READ_AGAIN, _KEPT = 6_000, 512
_PATIENCE_S = 3.0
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


def _body(turn: LastTurn, reply: str, thought: str, question: Question) -> Optional[dict]:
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
        [answer, {"role": "user", "content": question.text}], None, getattr(turn.backend, "markup_profile", None)
    )
    body = {key: sent[key] for key in _PROMPT_KEYS if sent.get(key) is not None}
    body.update(
        messages = [
            *messages,
            *added,
            {"role": "assistant", "reasoning_content": question.thought, "content": question.start},
        ],
        continue_final_message = True,
        add_generation_prompt = False,
        stop = list(question.ends),
        stream = True,
        temperature = 0.2,
        max_tokens = question.room,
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


class Busy(Exception):
    """Some chat is being answered."""


def _wait_for_quiet() -> None:
    """The run that was just seen to finish is still being put away for a moment."""
    from state import active_generations

    until = time.monotonic() + _PATIENCE_S
    while active_generations.active_thread_ids():
        if time.monotonic() > until:
            raise Busy
        time.sleep(0.1)


def ask(kind: str, thread_id: str, reply: str, thought: str = "") -> Optional[str]:
    """The model's short answer, or None where it has none or something else came up."""
    import httpx

    from core.inference.llama_cpp import LlamaCppBackend

    turn = find(thread_id)
    if turn is None or not reply.strip():
        return None
    _wait_for_quiet()
    where = turn.where()
    body = _body(turn, reply, thought, _QUESTIONS[kind]) if where else None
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
    if kind == "recap":
        return tidy_recap(said)
    guess = tidy(said)
    if not guess or _plain(guess) in _asked_before(turn):
        return None
    # A small model may start its own answer over instead of writing for the user.
    return None if _plain(reply).startswith(_plain(guess)) else guess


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
    whole chat again for it. Reading the last turn again is not held against it: a template that drops
    earlier thoughts makes the user's next message do the same."""
    model = (url, turn.payload.get("model"))
    read, kept = timings.get("prompt_n") or 0, timings.get("cache_n") or 0
    reads_again = read > _READ_AGAIN and kept < _KEPT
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


def tidy_recap(said: str) -> Optional[str]:
    """One or two whole sentences, or None where nothing useful was said."""
    text = re.sub(r"\s+", " ", said.replace("**", "").replace("`", "")).strip(" →" + _QUOTES)
    ends = [match.end() for match in re.finditer(r"[.!?…](?=\s|$)|[。！？]", text)]
    if ends and ends[-1] < len(text):
        # Cut off in the middle of a sentence.
        text = text[: ends[-1]]
    return text if ends and 12 <= len(text) <= 420 and "<" not in text else None
