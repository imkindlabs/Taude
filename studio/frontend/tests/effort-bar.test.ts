// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { cellHeat, cellNoise } from "../src/features/chat/components/effort-stream.ts";
import { barPosition, nearestStop, stopAfterKey } from "../src/features/chat/components/effort-stops.ts";
import { readSrc } from "./helpers/kit.ts";

test("the knob rests on evenly spaced stops and lands on the nearest one", () => {
  assert.deepEqual([0, 1, 2, 3].map((i) => barPosition(i, 240, 4)), [0, 80, 160, 240]);
  assert.equal(nearestStop(0, 240, 4), 0);
  assert.equal(nearestStop(39, 240, 4), 0);
  assert.equal(nearestStop(41, 240, 4), 1);
  assert.equal(nearestStop(500, 240, 4), 3);
  assert.equal(nearestStop(-20, 240, 4), 0);
  // Not measured yet, or a model with one level.
  assert.equal(nearestStop(10, 0, 4), 0);
  assert.equal(barPosition(0, 240, 1), 0);
});

test("arrow keys, Home and End move the bar; other keys are left alone", () => {
  assert.equal(stopAfterKey("ArrowRight", 1, 4), 2);
  assert.equal(stopAfterKey("ArrowRight", 3, 4), 3);
  assert.equal(stopAfterKey("ArrowLeft", 0, 4), 0);
  assert.equal(stopAfterKey("Home", 2, 4), 0);
  assert.equal(stopAfterKey("End", 0, 4), 3);
  assert.equal(stopAfterKey("Tab", 0, 4), null);
});

test("the stream is hottest at the knob, thins out behind it, and has poured only as far as its front", () => {
  const average = (from: number, to: number, front = 1.2) => {
    let sum = 0;
    let n = 0;
    for (let c = from; c < to; c++)
      for (let r = 0; r < 5; r++)
        for (let s = 0; s < 20; s++) {
          sum += cellHeat(c / 50, -c, r, s * 0.21, front);
          n++;
        }
    return sum / n;
  };
  assert.ok(average(0, 10) > average(20, 30) * 1.5);
  assert.ok(average(20, 30) > average(40, 50) * 1.5);
  assert.equal(cellHeat(0.6, -30, 2, 1, 0.5), 0);
  assert.equal(cellHeat(-0.1, 1, 2, 1, 1.2), 0);
  for (let i = 0; i < 500; i++) {
    const noise = cellNoise(i, i % 7);
    assert.ok(noise >= 0 && noise < 1);
    const heat = cellHeat((i % 50) / 50, -i, i % 5, i / 9, 1.2);
    assert.ok(heat >= 0 && heat <= 1);
  }
});

test("only the highest of three or more stops burns, and nothing is drawn while it doesn't", () => {
  const bar = readSrc("features/chat/components/effort-bar.tsx");
  assert.match(bar, /const top = count > 2 && index === count - 1;/);
  // The word beside the model follows the same rule.
  assert.match(readSrc("features/chat/components/composer-footer.tsx"), /const top = levels\.length > 2 && at === levels\.length - 1;/);
  const stream = readSrc("features/chat/components/effort-stream.ts");
  assert.match(stream, /frame = on \|\| heat > 0 \? requestAnimationFrame\(tick\) : 0;/);
  assert.match(bar, /prefers-reduced-motion: reduce/);
  // The bright logo red, not the muted one the rest of the app uses.
  assert.match(readSrc("index.css"), /\[data-effort-top\] \.effort-bar-word \{\s*color: #ff1420;/);
});
