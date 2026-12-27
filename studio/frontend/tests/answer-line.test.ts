// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { isFirstInLine, isOnScreen, lineUp } from "../src/components/assistant-ui/answer-line.ts";

test("with several questions the keys answer the first, then the next", () => {
  const leaveA = lineUp("a", "page");
  const leaveB = lineUp("b", "page");
  assert.equal(isFirstInLine("a", "page"), true);
  assert.equal(isFirstInLine("b", "page"), false);
  leaveA();
  assert.equal(isFirstInLine("b", "page"), true);
  leaveB();
  assert.equal(isFirstInLine("b", "page"), false);
});

test("a side chat's question has keys of its own", () => {
  const leavePage = lineUp("a", "page");
  const leaveSide = lineUp("b", "side-1");
  assert.equal(isFirstInLine("a", "page"), true);
  assert.equal(isFirstInLine("b", "side-1"), true);
  leavePage();
  leaveSide();
});

test("a question counts as seen when its middle is in view, however tall it is", () => {
  const view = { top: 0, bottom: 800 };
  assert.equal(isOnScreen({ top: 700, bottom: 780 }, view), true);
  assert.equal(isOnScreen({ top: 790, bottom: 860 }, view), false);
  assert.equal(isOnScreen({ top: -300, bottom: -100 }, view), false);
  assert.equal(isOnScreen({ top: -200, bottom: 1000 }, view), true);
});
