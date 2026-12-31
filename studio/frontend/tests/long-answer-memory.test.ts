// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// An answer of hundreds of steps weighs what it says, and not the square of it.

import assert from "node:assert/strict";
import test from "node:test";
import { setFlagsFromString } from "node:v8";
import { runInNewContext } from "node:vm";

import { createSegmentedAssistantText } from "../src/features/chat/utils/incremental-assistant-content.ts";
import { ownText } from "../src/features/chat/utils/own-text.ts";
import { parseAssistantContent } from "../src/features/chat/utils/parse-assistant-content.ts";

setFlagsFromString("--expose-gc");
const gc = runInNewContext("gc") as () => void;

function heapMB(): number {
  gc();
  return process.memoryUsage().heapUsed / 1048576;
}

const step = (n: number) =>
  `<think>${`thought ${n} `.repeat(40)}</think>${`Now step ${n}. `.repeat(20)}`;

test("the steps before a tool call stay the very same parts", () => {
  const text = createSegmentedAssistantText();
  text.appendText(step(1));
  let raw = step(1);
  const [first] = text.runs(raw, []);
  const boundaries = [raw.length];
  const [closed, open] = text.runs(raw, boundaries);
  assert.equal(closed.length, 2);
  assert.ok(closed.every((part, index) => part === first[index]));
  assert.deepEqual(open, []);
  text.appendText(step(2));
  raw += step(2);
  boundaries.push(raw.length);
  const runs = text.runs(raw, boundaries);
  assert.equal(runs.length, 3);
  assert.ok(runs[0].every((part, index) => part === first[index]));
});

test("a tool call placed before the end of the text cuts only the last run", () => {
  const text = createSegmentedAssistantText();
  const raw = step(1) + step(2);
  text.appendText(raw);
  const one = text.runs(raw, [step(1).length]);
  const early = step(1).length + 30;
  const two = text.runs(raw, [step(1).length, early]);
  assert.ok(two[0].every((part, index) => part === one[0][index]));
  assert.deepEqual(two[1], parseAssistantContent(raw.slice(step(1).length, early)));
  assert.deepEqual(two[2], parseAssistantContent(raw.slice(early)));
});

for (const trustAppends of [true, false]) {
  test(`600 steps are held once (${trustAppends ? "appended" : "read again each time"})`, () => {
    const text = createSegmentedAssistantText({ trustAppends });
    const shown: unknown[] = [];
    const boundaries: number[] = [];
    let raw = "";
    const before = heapMB();
    for (let n = 0; n < 600; n += 1) {
      text.appendText(step(n));
      raw += step(n);
      boundaries.push(raw.length);
      // The screen keeps the part it first drew for a step, since later ones say the same.
      shown.push(text.runs(raw, [...boundaries]).at(-2));
    }
    const grown = heapMB() - before;
    assert.equal(shown.length, 600);
    // The text is 0.5 MB. Pieces that point into the text of their time held 150 MB.
    assert.ok(grown < 12, `${grown.toFixed(1)} MB`);
  });
}

test("a text of its own says the same", () => {
  for (const said of ["", "short", "a longer piece of text", 'quotes " and \\ and \n', "\uFDD0think> kept", "half \uD83D of a face", "äöü 漢字 🙂 ".repeat(5)]) {
    assert.equal(ownText(said), said);
  }
});
