// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

import { parseBinding } from "../src/features/settings/lib/keyboard-shortcuts.ts";
import { type Held, holdsModifiers } from "../src/features/settings/lib/held-keys.ts";

const read = (path: string) => readFileSync(new URL(`../src/${path}`, import.meta.url), "utf8").replace(/\r\n/g, "\n");
const held = (...keys: (keyof Held)[]): Held => ({ ctrlKey: false, metaKey: false, altKey: false, shiftKey: false, ...Object.fromEntries(keys.map((key) => [key, true])) });

test("numbers show for exactly the keys that open a chat", () => {
  const plain = parseBinding("Mod+Digit1");
  const withAlt = parseBinding("Mod+Alt+Digit1");
  assert.ok(plain && withAlt);
  assert.equal(holdsModifiers(plain, held("ctrlKey"), false), true);
  assert.equal(holdsModifiers(plain, held("metaKey"), true), true);
  assert.equal(holdsModifiers(plain, held("ctrlKey"), true), false);
  assert.equal(holdsModifiers(plain, held("ctrlKey", "shiftKey"), false), false);
  assert.equal(holdsModifiers(plain, held("ctrlKey", "altKey"), false), false);
  assert.equal(holdsModifiers(withAlt, held("ctrlKey", "altKey"), false), true);
});

test("a shortcut on Shift or a bare key never fills the sidebar with numbers", () => {
  const shift = parseBinding("Shift+Digit1");
  if (shift) assert.equal(holdsModifiers(shift, held("shiftKey"), false), false);
  const bare = parseBinding("F5");
  if (bare) assert.equal(holdsModifiers(bare, held(), false), false);
});

test("search inside a chat stands in the chat's menu and can keep to one side", () => {
  assert.match(read("features/chat/components/chat-header-menu.tsx"), /triggerShortcut\("findInPage"\)[\s\S]{0,60}\{t\("chatMenu\.find"\)\}\s*<Shortcut id="findInPage" \/>/);
  const thread = read("components/assistant-ui/thread.tsx");
  for (const side of ["user", "assistant"]) assert.ok(thread.includes(`data-role="${side}"`), side);
  assert.match(read("features/find-in-page/components/find-bar.tsx"), /WHOSE: readonly Whose\[\] = \["all", "user", "assistant"\]/);
});
