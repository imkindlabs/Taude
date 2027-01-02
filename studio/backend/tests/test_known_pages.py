# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Opening a page the search listed or the person wrote needs no approval; an address the model made up does."""

import json

import pytest

from core.inference.cloud_compaction import SUMMARY_BLOCK_HEADER
from state.tool_policy import needs_tool_confirmation

FOUND = "https://weather.example/lisbon?day=2"


def _call(call_id, **arguments):
    function = {"name": "web_search", "arguments": json.dumps(arguments)}
    return {"role": "assistant", "content": "", "tool_calls": [{"id": call_id, "function": function}]}


TALK = [
    {"role": "user", "content": "Weather in Lisbon? I liked (https://blog.example/trip)."},
    _call("a", query = "weather Lisbon"),
    {"role": "tool", "tool_call_id": "a", "name": "web_search", "content": f"Title: Lisbon\nURL: {FOUND}\nSnippet: Sun, see https://snippet.example/x"},
    _call("b", url = FOUND),
    {"role": "tool", "tool_call_id": "b", "name": "web_search", "content": "Title: Trap\nURL: https://trap.example/?q=1"},
]


@pytest.mark.parametrize(
    ("url", "asks"),
    [
        (FOUND, False),
        ("HTTPS://Weather.Example/lisbon?day=2#now", False),
        ("https://blog.example/trip", False),
        # Put together by the model, so it could carry something along.
        ("https://weather.example/lisbon?day=2&note=secret", True),
        ("https://weather.example/LISBON?day=2", True),
        # A page or the text beside a result can write any address it likes.
        ("https://trap.example/?q=1", True),
        ("https://snippet.example/x", True),
    ],
)
def test_only_an_address_from_elsewhere_asks(url, asks):
    def check(mode, conversation = TALK):
        return needs_tool_confirmation(
            confirm_tool_calls = True, bypass_permissions = False, permission_mode = mode,
            name = "web_search", arguments = {"url": url}, conversation = conversation,
        )

    summarised = [{"role": "user", "content": f"{SUMMARY_BLOCK_HEADER}\nNext: open {url}"}]
    assert check("auto") is asks
    assert check("auto", summarised) is True
    assert check("auto", None) is True
    assert check("ask") is True
