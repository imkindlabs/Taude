# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""What a linked device may ask for. Anything that is not on this list is refused.

Three levels for phones: ``watch`` reads, ``chat`` also writes, stops and answers approvals, ``full`` also changes
files' history, models and tasks. No level can turn off the folder lock, choose a working folder, give
itself or a chat full access, read a key or a password, or link another device: those have no line
here at all."""

from __future__ import annotations

import re
from typing import Optional
from urllib.parse import unquote

WATCH = "watch"
CHAT = "chat"
FULL = "full"
LEVELS = (WATCH, CHAT, FULL)

# Another computer of the same person. It shows this one's own window, so it may do what that window does,
# except change who else may come in, or the passwords and keys that guard this computer.
ALL = "all"
_NEVER = ("/api/auth", "/api/linked-devices", "/api/linked", "/api/computers")
_COMPUTER = ("/api/linked/hello", "/api/linked/me", "/api/linked/clipboard")

_ID = r"[A-Za-z0-9_.:~%-]+"
_CHATS = "/api/chat"
_STUDIO = "/api/inference"

_RULES: tuple[tuple[str, str, str], ...] = (
    # The phone's own addresses. Each one that changes something checks its level again by path.
    (WATCH, "GET", r"/api/linked/(me|home|live|models|image-models|machine|connectors|skills)"),
    (WATCH, "GET", rf"/api/linked/skills/{_ID}"),
    # A skill is a text that is on the computer already; the switch is for every chat there.
    (FULL, "PUT", rf"/api/linked/skills/{_ID}"),
    (WATCH, "GET", rf"/api/linked/threads/{_ID}(/(live|older|background))?"),
    (WATCH, "GET", rf"/api/linked/threads/{_ID}/messages/{_ID}(/(whole|pictures/{_ID}))?"),
    (WATCH, "GET", r"/api/linked/search"),
    (WATCH, "PUT", r"/api/linked/me"),
    (WATCH, "DELETE", r"/api/linked/me"),
    (CHAT, "POST", r"/api/linked/(turn|stop|approve|voice|speak)"),
    # Reading aloud is work for this computer's processor, like a reply is.
    (CHAT, "GET", r"/api/linked/voices"),
    (CHAT, "POST", rf"/api/linked/threads/{_ID}/(retry|edit|fork|keep|rewind)"),
    # Putting the files back is more than taking the chat back.
    (FULL, "POST", rf"/api/linked/threads/{_ID}/rewind/files"),
    (CHAT, "PUT", rf"/api/linked/threads/{_ID}/pins"),
    (CHAT, "POST", rf"/api/linked/threads/{_ID}/queue/send"),
    # Ending a command is what Stop does too.
    (CHAT, "POST", rf"/api/linked/threads/{_ID}/background/{_ID}/stop"),
    (CHAT, "DELETE", rf"/api/linked/threads/{_ID}/queue/{_ID}"),
    (CHAT, "PATCH", rf"/api/linked/threads/{_ID}"),
    (CHAT, "DELETE", rf"/api/linked/threads/{_ID}"),
    (FULL, "POST", r"/api/linked/(load|unload|words)"),
    (FULL, "POST", rf"/api/linked/image-models/({_ID}/start|stop)"),
    # Only while the owner shares it, and never what a password manager put there.
    (FULL, "GET", r"/api/linked/clipboard"),
    (FULL, "PUT", r"/api/linked/clipboard"),
    # A website that is being built here can do whatever its maker lets it, so it takes the highest level.
    (FULL, "GET", r"/api/linked/websites"),
    (FULL, "POST", rf"/api/linked/websites/(\d{{1,5}}/)?visits/{_ID}"),
    # What every chat on the computer is told, and what it remembers of the person: not for a guest's phone.
    (FULL, "GET", r"/api/linked/instructions"),
    (FULL, "PUT", r"/api/linked/instructions"),
    # A new, empty folder where this computer wants it. Which of its folders a project works in is never the phone's choice.
    (FULL, "POST", r"/api/linked/projects"),
    # The same with a copy of one of the person's repositories in it, and whether its work goes back there by itself.
    (FULL, "POST", r"/api/linked/projects/copy"),
    (FULL, "PATCH", rf"/api/linked/projects/{_ID}"),
    # Signing in happens at GitHub, with a code. What comes of it stays here.
    (FULL, "GET", r"/api/linked/github(/repositories)?"),
    (FULL, "POST", rf"/api/linked/github/code(/{_ID})?"),
    # Reading what Chat already serves.
    (WATCH, "GET", rf"{_CHATS}/projects(/{_ID}(/(files(/(search|content))?|changes(/diff)?))?)?"),
    (WATCH, "GET", rf"{_CHATS}/projects/{_ID}/git(/(log|branches|pull-request|commits/{_ID}(/diff)?))?"),
    (WATCH, "GET", rf"{_CHATS}/attachments/{_ID}/{_ID}/file"),
    (WATCH, "GET", rf"{_STUDIO}/(status|load-progress|loaded-models)"),
    (WATCH, "GET", rf"{_STUDIO}/(images|video|audio)/gallery(/{_ID}/(file|frame))?"),
    (WATCH, "GET", rf"{_STUDIO}/(images|video)/(status|queue|generate-progress|load-progress)"),
    (WATCH, "GET", rf"{_STUDIO}/search-images/{_ID}"),
    # What a model made in a chat, but none of the hidden files that may lie beside it.
    (WATCH, "GET", rf"{_STUDIO}/sandbox/{_ID}(/(?!\.|%2[eE]){_ID})*"),
    (WATCH, "GET", rf"/api/library(/uploads/{_ID}/file|/items/thumbnail)?"),
    (WATCH, "GET", rf"/api/scheduled-tasks(/runs|/{_ID})?"),
    (WATCH, "GET", r"/api/skills"),
    # Pictures and video are made on this computer's graphics card, like a reply is.
    (CHAT, "POST", rf"{_STUDIO}/images/(queue|generate/cancel)"),
    (CHAT, "POST", rf"{_STUDIO}/images/queue/{_ID}/cancel"),
    (FULL, "DELETE", rf"{_STUDIO}/(images|video|audio)/gallery/{_ID}"),
    (FULL, "POST", rf"{_CHATS}/projects/{_ID}/git/(commit|undo-commit|push|pull|fetch|update|switch|draft|discard|restore|pull-request(/merge)?)"),
    # The name on saved steps, for this one project and never for all of the computer's git.
    (FULL, "PUT", rf"{_CHATS}/projects/{_ID}/git/identity"),
    (FULL, "POST", rf"/api/scheduled-tasks/{_ID}/run"),
    (FULL, "POST", r"/api/scheduled-tasks"),
    (FULL, "PATCH", rf"/api/scheduled-tasks/{_ID}"),
    (FULL, "DELETE", rf"/api/scheduled-tasks/{_ID}"),
)

_COMPILED = tuple(
    (LEVELS.index(level), method, re.compile(pattern)) for level, method, pattern in _RULES
)


def needed_level(method: str, path: str) -> Optional[str]:
    """The lowest level that may do this, or None when no device may."""
    if "%2f" in path.lower() or "%5c" in path.lower() or ".." in path or "//" in path:
        return None
    needed = [
        rank
        for rank, allowed, pattern in _COMPILED
        if allowed == method and pattern.fullmatch(path)
    ]
    return LEVELS[min(needed)] if needed else None


def _may_all(path: str) -> bool:
    plain = unquote(path)
    if plain in _COMPUTER:
        return True
    if any(plain == closed or plain.startswith(closed + "/") for closed in _NEVER):
        return False
    return plain.startswith(("/api/", "/v1/"))


def may(level: str, method: str, path: str) -> bool:
    if level == ALL:
        return _may_all(path)
    needed = needed_level(method, path)
    return (
        needed is not None and level in LEVELS and LEVELS.index(level) >= LEVELS.index(needed)
    )
