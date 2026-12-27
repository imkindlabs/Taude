// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// Rendered coverage lives in tests/studio/playwright_user_message_time.py.
import assert from "node:assert/strict";
import test from "node:test";
import { readSrc } from "./helpers/kit.ts";
import { messageTimestamp } from "../src/lib/message-timestamp.ts";

const THREAD = readSrc("components/assistant-ui/thread.tsx");
const ACTIONS = readSrc("components/assistant-ui/user-message-actions.tsx");
const TIME = readSrc("components/assistant-ui/user-message-time.tsx");

test("user messages use the tested footer and focus/touch reveal", () => {
  const start = THREAD.indexOf("const UserMessage: FC = () => {");
  assert.notEqual(start, -1);
  const message = THREAD.slice(
    start,
    THREAD.indexOf("const EditComposer:", start),
  );
  assert.match(message, /useActionBarFocusReveal\(\)/);
  assert.match(message, /tabIndex=\{0\}/);
  assert.match(message, /\{\.\.\.focusReveal\}/);
  assert.match(message, /<UserMessageFooter>/);
  assert.match(message, /<UserMessageActionBar showTime=\{showTime\}>/);
  assert.match(message, /aui-user-reveal-sentinel/);
  assert.match(message, /aui-user-message-content-wrapper flex w-full/);
  // Always in sight, the time before the buttons, so that these end where the bubble ends.
  assert.match(ACTIONS, /autohide="never"/);
  assert.match(ACTIONS, /\{showTime \? <UserMessageTime \/> : null\}\s*<div className="aui-user-action-controls/);
});

test("the timestamp keeps no clock of its own; one clock serves every message", () => {
  assert.doesNotMatch(TIME, /setInterval|setTimeout|useEffect/);
});

test("only known, valid message times are displayed", () => {
  const createdAt = new Date("2025-09-11T23:22:00Z");
  assert.equal(messageTimestamp({ createdAt }), createdAt.getTime());
  assert.equal(messageTimestamp({}), undefined);
  assert.equal(messageTimestamp({ createdAt: new Date(NaN) }), undefined);
  assert.equal(
    messageTimestamp({
      createdAt,
      metadata: { custom: { createdAtEstimated: true } },
    }),
    undefined,
  );
  assert.equal(
    messageTimestamp({
      createdAt,
      metadata: { custom: { createdAtEstimated: false } },
    }),
    createdAt.getTime(),
  );
});
