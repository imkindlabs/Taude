// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { installLocalStorageFake, readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
installLocalStorageFake();
const { lastWords } = await import("../src/features/chat/utils/last-words.ts");

test("only what came after the last tool call is the answer", () => {
  const parts = [
    { type: "reasoning", text: "first" },
    { type: "text", text: "I'll read it." },
    { type: "tool-call" },
    { type: "reasoning", text: "index 0" },
    { type: "text", text: "Fixed." },
    { type: "text", text: "Tests pass." },
  ];
  assert.deepEqual(lastWords(parts), { reply: "Fixed.\nTests pass.", thought: "index 0" });
  assert.deepEqual(lastWords(parts.slice(3)), { reply: "Fixed.\nTests pass.", thought: "index 0" });
});

test("a turn that ends with a tool call has nothing to guess from", () => {
  assert.equal(lastWords([{ type: "text", text: "Reading." }, { type: "tool-call" }]).reply, "");
  assert.equal(lastWords([]).reply, "");
});

test("keys pass through while there is no guess, and while a word is being composed", () => {
  const hook = readSrc("features/chat/hooks/use-next-message.ts");
  assert.match(hook, /if \(!text \|\| event\.nativeEvent\.isComposing\) return;/);
  assert.match(hook, /event\.shiftKey \|\| event\.ctrlKey \|\| event\.altKey \|\| event\.metaKey\) return;/);
});
