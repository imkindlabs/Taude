# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""What Settings > Code says, for the server's own work with git."""

from typing import Optional


def _saved(name: str):
    from utils.device_sync_settings import get_client_preferences
    chat = get_client_preferences().get("chat")
    return chat.get(name) if isinstance(chat, dict) else None


def with_prefix(branch: str) -> str:
    """A name the model gave, with the person's prefix in front. One that has its own stays."""
    prefix = str(_saved("branchPrefix") or "").strip("/ ")
    return f"{prefix}/{branch}" if prefix and branch and "/" not in branch else branch


def opens_pulls() -> Optional[str]:
    """How a turn's new commits get a pull request by themselves: "draft", "ready", or not at all."""
    how = _saved("openPulls")
    return how if how in ("draft", "ready") else None


def fixes_pulls() -> bool:
    return _saved("fixPulls") is True


def copies_inside() -> bool:
    return _saved("separateCopies") == "inside"
