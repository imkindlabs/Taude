# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The app's name where it changes what the server does: folder names, window titles, what other services see.

Sentences are not listed here. They keep upstream's wording in the source, so its updates still merge, and
scripts/brand_server.py renames them when the server is built. tests/studio/test_brand_server.py keeps this
name equal to the interface's (studio/frontend/src/config/brand.ts).
"""

BRAND_NAME = "Bleep"
APP_ID = "app.bleep.desktop"
# The project this app is built on. Split so the build never renames it.
UPSTREAM_NAME = "Un" + "sloth"
UPSTREAM_APP_ID = "ai.unsloth.studio"
UPSTREAM_SOURCE_URL = "https://github.com/unslothai/unsloth"
# This app's own page. Empty until it is published.
SOURCE_URL = ""


def user_agent() -> str:
    """For services that ask who is calling and where to read about it."""
    about = SOURCE_URL or f"built on {UPSTREAM_SOURCE_URL}"
    return f"{BRAND_NAME}/1.0 ({about})"
