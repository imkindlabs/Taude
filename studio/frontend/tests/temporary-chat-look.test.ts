// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();

const { joinLines } = await import("../src/features/chat/utils/redact-chat.ts");

test("words of one line share a bar, other lines and far columns don't", () => {
  const word = (left: number, top: number, width = 40) => ({ left, top, right: left + width, bottom: top + 20 });
  assert.deepEqual(joinLines([word(50, 0), word(0, 1)]), [{ left: 0, top: 0, right: 90, bottom: 21 }]);
  assert.equal(joinLines([word(0, 0), word(0, 26)]).length, 2);
  assert.equal(joinLines([word(0, 0), word(300, 0)]).length, 2);
});

test("a temporary chat is left by blacking it out, from the button, the menu and the keys", () => {
  assert.match(readSrc("features/chat/components/chat-header-menu.tsx"), /temporary \? \(\) => redactThen\(onToggle\) : onToggle/);
  assert.match(readSrc("features/chat/components/temporary-chat-save.tsx"), /onSelect=\{\(\) => redactThen\(onDiscard\)\}/);
  assert.match(readSrc("app/routes/__root.tsx"), /redactThen\(\(\) => startNewChat\(\{ standalone: true, incognito: false \}\)\)/);
});
