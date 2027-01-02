# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Which Taude this is. The one number for all its parts: the phone app is built with it as well
(``android/app/build.gradle.kts`` reads this file), so two ends of a link can tell who is behind.

Raise it with every release, and with it the one in ``studio/src-tauri/Cargo.toml``."""

from __future__ import annotations

import re

TAUDE_VERSION = "0.1.1"


def _parts(version: object) -> tuple[int, ...]:
    # The first ones did not say which they are, so they come before all others.
    found = re.match(r"\d+(?:\.\d+){0,3}", version) if isinstance(version, str) else None
    parts = [int(part[:9]) for part in found.group().split(".")] if found else []
    while parts and parts[-1] == 0:
        parts.pop()
    return tuple(parts)


def age(there: object, here: str = TAUDE_VERSION) -> str:
    """What the Taude over there is to this one: *older*, *newer* or *same*."""
    theirs, ours = _parts(there), _parts(here)
    return "same" if theirs == ours else "older" if theirs < ours else "newer"
