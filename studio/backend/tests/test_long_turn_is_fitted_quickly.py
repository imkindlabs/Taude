# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A turn of hundreds of tool calls is fitted into the window without counting it once per call."""

from __future__ import annotations

import copy
import json
import random
import re

import pytest

from core.inference import context_window as cw
from routes import inference


def _one_by_one(messages, start, kept_ids, target, count_tokens):
    """How the results used to be shortened. What the quicker way has to give as well."""
    turn = [dict(m) for m in messages[start:]]
    floor = [m for m in messages[:start] if m.get("role") in ("system", "developer") or id(m) in kept_ids] + turn
    over = count_tokens(floor) - target
    for message in turn:
        if over <= 0:
            break
        text = message.get("content")
        if message.get("role") != "tool" or not isinstance(text, str):
            continue
        if len(text) - inference._CLIPPED_RESULT_MIN_CHARS <= inference._CLIP_NOTICE_CHARS:
            continue
        low, high = inference._CLIPPED_RESULT_MIN_CHARS, len(text) - inference._CLIP_NOTICE_CHARS
        message["content"] = inference._clip_text(text, low)
        over = count_tokens(floor) - target
        if over > 0:
            continue
        while high - low > 64:
            middle = (low + high) // 2
            message["content"] = inference._clip_text(text, middle)
            if count_tokens(floor) <= target:
                low = middle
            else:
                high = middle
        message["content"] = inference._clip_text(text, low)
        over = count_tokens(floor) - target
    if over > 0:
        return False
    for original, clipped in zip(messages[start:], turn):
        if clipped.get("content") is not original.get("content"):
            original["content"] = clipped["content"]
    return True


def _turn(calls, chars, seed = 1):
    pick = random.Random(seed)
    words = ["the", "total", "Grüße", "漢字", "a" * 80, "price,", "0x" + "f" * 70, "\n", "ok"]
    messages = [{"role": "system", "content": "Be brief."}, {"role": "user", "content": "Check it."}]
    for n in range(calls):
        size = pick.randrange(chars)
        text = ""
        while len(text) < size:
            text += pick.choice(words) + " "
        messages.append({"role": "assistant", "content": None, "tool_calls": [{"id": f"c{n}", "type": "function", "function": {"name": "terminal", "arguments": "{}"}}]})
        messages.append({"role": "tool", "tool_call_id": f"c{n}", "content": text})
    return messages


@pytest.mark.parametrize("seed", range(12))
@pytest.mark.parametrize("part", [0.05, 0.3, 0.6, 0.9, 1.2])
def test_the_same_results_are_shortened_as_far(seed, part):
    messages = _turn(9, 3000, seed)
    count = cw.estimate_messages_tokens_conservative
    target = int(count(messages) * part)
    old, new = copy.deepcopy(messages), copy.deepcopy(messages)
    assert inference._clip_turn_tool_results(new, 1, set(), target, count) == _one_by_one(old, 1, set(), target, count)
    assert new == old


@pytest.mark.parametrize("can_fit", [True, False])
def test_a_long_turn_is_counted_a_few_times_only(can_fit):
    messages = _turn(400, 2000)
    target = int(cw.estimate_messages_tokens_conservative(messages) * 0.9) if can_fit else 50
    counted = []

    def count(some):
        counted.append(1)
        return cw.estimate_messages_tokens_conservative(some)

    fitted = inference._clip_turn_tool_results(messages, 1, set(), target, count)
    assert fitted is can_fit
    # It was 400 and more.
    assert len(counted) < 30


def _tokens_as_before(messages, dense_ascii):
    total = 0
    for message in messages:
        try:
            text = json.dumps(message, ensure_ascii = False)
        except TypeError:
            total += 1
            continue
        wide = len(text) - cw._ascii_count(text)
        if dense_ascii:
            total += max(1, wide + (len(text) - wide) // 2)
            continue
        runs = sum(cw._ascii_count(match.group(0)) for match in re.finditer(r"\S{64,}", text))
        total += max(1, wide + runs // 2 + (len(text) - wide - runs) // 4)
    return total


@pytest.mark.parametrize("dense", [False, True])
def test_the_count_is_the_same_and_holds_no_text(dense):
    for seed in range(20):
        messages = _turn(6, 1500, seed)
        for _again in range(2):
            assert cw.estimate_messages_tokens_conservative(messages, dense_ascii = dense) == _tokens_as_before(messages, dense)
            assert cw.estimate_messages_tokens(messages) == sum(
                max(1, len(json.dumps(message, ensure_ascii = False)) // 4) for message in messages
            )
    assert all(type(key) is int for key in cw._COUNTED)


@pytest.mark.parametrize("dense", [False, True])
def test_messages_that_look_alike_are_counted_each_for_itself(dense):
    odd = [
        {"role": "user", "content": [{"type": "text", "text": "a" * 90}, {"n": 1, "yes": True, "no": None}]},
        {"role": "user", "content": [{"type": "text", "text": "a" * 90}, {"n": True, "yes": 1, "no": None}]},
        {"role": "user", "content": [{"type": "text", "text": "a" * 90}, {"n": 1.0, "yes": "True"}]},
        {"role": "user", "content": ["漢" * 90, ["漢" * 90]]},
        {"role": "user", "content": ["漢" * 90, "漢" * 90]},
        {"role": "user", "content": {}},
        {"role": "user", "content": []},
        {"role": "user", "content": object()},
        {"role": "user", "content": {"a", "b"}},
    ]
    for _again in range(2):
        for message in odd:
            assert cw.estimate_messages_tokens_conservative([message], dense_ascii = dense) == _tokens_as_before([message], dense)
    assert len({cw.message_key(message) for message in odd[:7]}) == 7
    assert cw.message_key(odd[7]) is None


def test_a_message_is_the_same_in_whatever_order_it_was_put_together():
    call = {"id": "c", "type": "function", "function": {"name": "terminal", "arguments": "{}"}}
    turned = {"function": {"arguments": "{}", "name": "terminal"}, "type": "function", "id": "c"}
    assert cw.message_key({"role": "assistant", "content": None, "tool_calls": [call]}) == cw.message_key(
        {"tool_calls": [turned], "content": None, "role": "assistant"}
    )
    assert cw.message_key({"tool_calls": [call, {"id": "d"}]}) != cw.message_key({"tool_calls": [{"id": "d"}, call]})
    assert cw.message_key({"a": "b"}) != cw.message_key({"b": "a"})


def test_a_message_changed_in_place_is_counted_again():
    message = {"role": "tool", "content": "x" * 4000}
    before = cw.estimate_messages_tokens_conservative([message])
    message["content"] = "short"
    assert cw.estimate_messages_tokens_conservative([message]) < before


def test_what_is_remembered_is_limited(monkeypatch):
    monkeypatch.setattr(cw, "_COUNTED_MAX", 8)
    monkeypatch.setattr(cw, "_COUNTED", {})
    for n in range(40):
        cw.estimate_messages_tokens_conservative([{"role": "user", "content": str(n)}])
        assert len(cw._COUNTED) <= 8
