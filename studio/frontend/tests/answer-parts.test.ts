// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

import {
  furtherBack,
  KEEP_PARTS,
  movedOn,
  rangesFrom,
  SLACK_PARTS,
  startWith,
  stepsBefore,
} from "../src/components/assistant-ui/answer-parts-window.ts";

const steps = (count: number) => Array.from({ length: count }, () => ["reasoning", "text", "tool-call"]).flat();

test("neighbouring tool calls and thoughts are drawn as one group each", () => {
  const types = ["reasoning", "reasoning", "tool-call", "tool-call", "text", "tool-call", "source"];
  assert.deepEqual(rangesFrom(types, 0), [
    { type: "thoughts", startIndex: 0, endIndex: 1 },
    { type: "tools", startIndex: 2, endIndex: 3 },
    { type: "single", index: 4 },
    { type: "tools", startIndex: 5, endIndex: 5 },
    { type: "single", index: 6 },
  ]);
  assert.deepEqual(rangesFrom(types, 5).length, 2);
  assert.deepEqual(rangesFrom([], 0), []);
});

test("an ordinary answer is there as a whole", () => {
  assert.equal(movedOn(steps(60), 0), 0);
  assert.equal(movedOn([], 0), 0);
});

test("a growing answer keeps its latest parts, and its start moves in leaps", () => {
  let from = 0;
  let moves = 0;
  for (let count = 1; count <= 2000; count += 1) {
    const types = steps(count);
    const next = movedOn(types, from);
    assert.ok(next >= from);
    if (next !== from) moves += 1;
    from = next;
    assert.ok(types.length - from <= KEEP_PARTS + SLACK_PARTS, `${types.length - from} at ${count}`);
  }
  assert.ok(moves > 0 && moves <= 6000 / SLACK_PARTS);
});

test("a group stays in one piece, unless it is a very long one", () => {
  const short = [...steps(100), ...Array<string>(10).fill("tool-call"), ...steps(38)];
  const from = movedOn(short, 0);
  // Counted back from the end it would start inside the ten calls, or right at one of their neighbours.
  assert.notEqual(short[from - 1] === "tool-call" && short[from] === "tool-call", true);
  const long = Array<string>(1000).fill("tool-call");
  assert.equal(movedOn(long, 0), 1000 - KEEP_PARTS);
});

test("the line goes back page by page, to the very first step", () => {
  const types = steps(300);
  let from = movedOn(types, 0);
  const pages: number[] = [];
  while (from > 0) {
    const next = furtherBack(types, from);
    assert.ok(next < from);
    pages.push(from - next);
    from = next;
  }
  assert.equal(from, 0);
  assert.ok(pages.length >= 5 && pages.every((page) => page <= KEEP_PARTS + SLACK_PARTS + 40));
});

test("a jump to a step brings what led to it as well", () => {
  const types = steps(300);
  assert.equal(startWith(types, 20), 0);
  const from = startWith(types, 600);
  assert.ok(from <= 594 && from > 580);
});

test("it says how many steps wait above", () => {
  assert.equal(stepsBefore(steps(10), 30), 10);
  assert.equal(stepsBefore(["text", "text", "text"], 2), 2);
});

test("an answer is drawn by it, and the Focus view hides the line with the steps", () => {
  const read = (path: string) => readFileSync(new URL(`../src/${path}`, import.meta.url), "utf8");
  assert.match(read("components/assistant-ui/thread.tsx"), /<AnswerParts components=\{ASSISTANT_PART_COMPONENTS\} \/>/);
  assert.match(read("index.css"), /\[data-steps="folded"\]\s*> :is\(\s*\[data-slot="earlier-steps"\]/);
});
