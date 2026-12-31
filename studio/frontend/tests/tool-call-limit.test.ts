// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

import { toolCallLimit } from "../src/features/chat/utils/tool-call-limit.ts";
import { installLocalStorageFake, registerStoreStubResolver } from "./helpers/kit.ts";

registerStoreStubResolver();
installLocalStorageFake();
const { sanitizeChatSettings } = await import("../src/features/chat/utils/chat-settings-storage.ts");

const read = (path: string) => readFileSync(new URL(`../src/${path}`, import.meta.url), "utf8");

test("Chat and Code each have a limit of their own", () => {
  const limits = { maxToolCallsPerMessage: 50, maxToolCallsInCode: 9999 };
  assert.equal(toolCallLimit(limits, false), 50);
  assert.equal(toolCallLimit(limits, true), 9999);
  assert.equal(toolCallLimit({ ...limits, maxToolCallsInCode: 0 }, true), 0);
});

test("Code starts without a limit", () => {
  assert.match(read("features/chat/stores/chat-runtime-store.ts"), /\n {2}maxToolCallsInCode: UNLIMITED_TOOL_CALLS,/);
});

test("every request takes the limit of the side it comes from", () => {
  const adapter = read("features/chat/api/chat-adapter.ts");
  const sent = adapter.match(/max_tool_calls_per_message: [^\n]*/g) ?? [];
  assert.equal(sent.length, 3);
  for (const line of sent) assert.match(line, /toolCallLimit\((?:state|runtime), codeWorkspace\)/);
});

test("the limit for Code is saved, off included", () => {
  assert.equal(sanitizeChatSettings({ maxToolCallsInCode: 0 }).maxToolCallsInCode, 0);
  assert.equal(sanitizeChatSettings({ maxToolCallsInCode: 9999 }).maxToolCallsInCode, 9999);
  assert.equal(sanitizeChatSettings({ maxToolCallsInCode: "x" as never }).maxToolCallsInCode, undefined);
});
