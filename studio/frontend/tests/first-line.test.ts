// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { firstLine } from "../src/features/chat/lib/first-line.ts";

test("the first line of an answer is read without its marks", () => {
  assert.equal(firstLine("## The **cart** works\n\nMore"), "The cart works");
  assert.equal(firstLine("\n- Added `cart.js`, see [the page](shop.html)"), "Added cart.js, see the page");
  assert.equal(firstLine("1. First step"), "First step");
});

test("code, rules and empty lines are passed over", () => {
  assert.equal(firstLine("```js\nconst a = 1;\n```\n---\nDone."), "Done.");
  assert.equal(firstLine("```js\nconst a = 1;"), "");
  assert.equal(firstLine(""), "");
});

test("a minus inside a sentence and other scripts stay", () => {
  assert.equal(firstLine("2 - 1 is 1"), "2 - 1 is 1");
  assert.equal(firstLine("**سلة** جاهزة"), "سلة جاهزة");
});
