// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";

const THREAD = readSrc("components/assistant-ui/thread.tsx");

function component(name: string): string {
  const start = THREAD.search(new RegExp(`const ${name}: FC(?:<[^>]*>)? = \\(`));
  assert.notEqual(start, -1, `${name} is gone; this test needs rewriting`);
  return THREAD.slice(start, THREAD.indexOf("\n};", start));
}




const names = (bar: string) => [...bar.matchAll(/<(\w+Button|MessageStopReading|MessageTiming|ForkCountBadge)\b/g)].map((m) => m[1]);

test("a reply's bar: copy, fork, pin, read aloud, side chat, again, speed", () => {
  const bar = component("AssistantActionBar");
  const order = ["<CopyButton", "<ForkMessageButton", "<PinAnswerButton", "ActionBarPrimitive.Speak", "<AskInSideChatButton", "ActionBarPrimitive.Reload", "<MessageTiming"].map((part) => bar.indexOf(part));
  assert.ok(order.every((at, index) => at > (order[index - 1] ?? 0)), String(order));
  assert.match(bar, /\{code && <ForkMessageButton \/>\}/);
  // Deleting and editing an answer belong to role play; elsewhere they are a right-click away or gone.
  assert.match(bar, /\{inCharacterChat && <DeleteMessageButton \/>\}/);
  assert.match(bar, /\{inCharacterChat && <EditAssistantMessageButton \/>\}/);
  assert.ok(!bar.includes("ActionBarMorePrimitive"));
});

test("a prompt's bar: fork, rewind and copy in Code, edit and copy in Chat", () => {
  const bar = component("UserActionBar");
  assert.match(bar, /\{code \? \(\s*<>\s*<ForkCountBadge \/>\s*<ForkMessageButton \/>\s*<RewindMessageButton \/>\s*<\/>\s*\) : \(\s*<EditMessageButton \/>\s*\)\}\s*<CopyButton \/>/);
  assert.deepEqual(names(bar).filter((name) => name === "DeleteMessageButton").length, 1);
  assert.match(bar, /\{inCharacterChat && <DeleteMessageButton \/>\}/);
});

test("the rarer commands open with a right-click on the answer, links and marked text excepted", () => {
  const menu = THREAD.slice(THREAD.indexOf("const AnswerMenu: FC"), THREAD.indexOf("// A character reply shows the model"));
  for (const item of ["<MessageMenuTime", "<ContinueResponseMenuItem />", "<EditAssistantMessageMenuItem />", "ExportMarkdown", "saveToProjectSources"]) {
    assert.ok(menu.includes(item), item);
  }
  assert.match(THREAD, /if \(isEditing \|\| !opensAnswerMenu\(event\)\) return;/);
  assert.match(THREAD, /event\.shiftKey \|\| !window\.getSelection\(\)\?\.isCollapsed/);
});

test("the reply footer and bar wrap, so the wider bar never scrolls a narrow thread", () => {
  assert.match(THREAD, /"aui-assistant-message-footer [^"]*\bflex-wrap\b/);
  assert.match(THREAD, /"aui-assistant-action-bar-root [^"]*\bflex-wrap\b/);
});
