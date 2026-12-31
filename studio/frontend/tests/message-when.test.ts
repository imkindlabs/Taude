// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { readSrc } from "./helpers/kit.ts";

test("a message shows its time and, in brackets, how long ago that was", () => {
  const when = readSrc("components/assistant-ui/message-when.tsx");
  assert.match(when, /\{clock\} <span className="opacity-75">\(\{timeAgo\(locale, at, now\) \|\| t\("messageActions\.justNow"\)\}\)<\/span>/);
  assert.match(when, /useMinuteClock\(\)/);
});

test("one clock serves every message, and stops with the last of them", () => {
  const clock = readSrc("lib/minute-clock.ts");
  assert.equal(clock.match(/setInterval\(/g)?.length, 1);
  assert.match(clock, /if \(listeners\.size === 0 && timer !== null\) \{\s*clearInterval\(timer\);/);
});

test("message buttons never wait for the pointer; only a reply still being written has none", () => {
  const thread = readSrc("components/assistant-ui/thread.tsx");
  const bar = thread.slice(thread.indexOf("const AssistantActionBar: FC"), thread.indexOf("const UserMessage: FC"));
  assert.match(bar, /message\.status\?\.type === "running" && message\.speech == null/);
  assert.match(bar, /autohide="never"/);
  assert.doesNotMatch(bar, /hideWhenRunning/);
});
