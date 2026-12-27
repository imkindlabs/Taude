// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { chatLink, parseChatLink } from "../src/features/deep-links/chat-link.ts";

test("the link of a chat opens that chat", () => {
  for (const id of ["__LOCALID_pUVmC52", "3f0c9a52-7d1e-4a55-9b0e-0c2d8f7f1a11"]) {
    assert.equal(parseChatLink(chatLink(id)), id);
    assert.equal(parseChatLink(`${chatLink(id)}/`), id);
  }
  assert.equal(chatLink("a1", "http://127.0.0.1:8888"), "http://127.0.0.1:8888/chat?thread=a1");
});

test("a link can name a chat and nothing more", () => {
  for (const url of [
    "bleep://chat/",
    "bleep://chat/a1?q=delete%20everything",
    "bleep://chat/a1/../../settings",
    "bleep://chat/a1#x",
    "bleep://settings/a1",
    "https://example.com/bleep://chat/a1",
    `bleep://chat/${"a".repeat(129)}`,
  ])
    assert.equal(parseChatLink(url), null, url);
});
