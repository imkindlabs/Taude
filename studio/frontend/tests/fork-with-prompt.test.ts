// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { forkPoint, useCarriedPrompt } from "../src/features/chat/utils/fork-with-prompt.ts";
import { keyCaps } from "../src/features/settings/lib/key-caps.ts";

const said = (...roles: string[]) => roles.map((role, at) => ({ id: `${role[0]}${at}`, role }));

test("a fork goes on from the newest message, or from before the question being answered", () => {
  assert.equal(forkPoint(said("user", "assistant"), false), "a1");
  assert.equal(forkPoint(said("user", "assistant", "user", "assistant"), true), "a1");
  // The reply has not begun yet.
  assert.equal(forkPoint(said("user", "assistant", "user"), true), "a1");
  // The first question of a chat has nothing before it.
  assert.equal(forkPoint(said("user", "assistant"), true), undefined);
  assert.equal(forkPoint([], false), undefined);
});

test("only the fork it was written for takes the prompt, and only once", () => {
  const { carry, take } = useCarriedPrompt.getState();
  carry({ threadId: "fork", text: "Try it with three items", files: [] });
  assert.equal(take("another"), null);
  assert.equal(take("fork")?.text, "Try it with three items");
  assert.equal(take("fork"), null);
});

test("shortcuts are shown key by key", () => {
  assert.deepEqual(keyCaps("Ctrl+Alt+Enter"), ["Ctrl", "Alt", "↵"]);
  assert.deepEqual(keyCaps("⌥⌘↩"), ["⌥", "⌘", "↵"]);
  assert.deepEqual(keyCaps("⌘Enter"), ["⌘", "↵"]);
  assert.deepEqual(keyCaps("Enter"), ["↵"]);
  assert.deepEqual(keyCaps("Ctrl++"), ["Ctrl", "+"]);
});
