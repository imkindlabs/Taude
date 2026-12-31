// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { startEffortStream } from "../src/features/chat/components/effort-stream.ts";

/** The farthest cell from the knob that the first picture shows, as a share of the track. */
function firstPicture(states: { edge: number; on: boolean }[]): number {
  let clock = 5000;
  const frames: ((now: number) => void)[] = [];
  const drawn: number[] = [];
  const global = globalThis as Record<string, unknown>;
  global.window = { devicePixelRatio: 1 };
  global.requestAnimationFrame = (run: (now: number) => void) => frames.push(run);
  global.cancelAnimationFrame = () => {};
  const now = performance.now;
  performance.now = () => clock;
  try {
    const ctx = {
      setTransform() {},
      clearRect: () => drawn.splice(0),
      fillRect: (x: number) => drawn.push(x),
    };
    const canvas = { clientWidth: 300, clientHeight: 24, width: 0, height: 0, getContext: () => ctx };
    const stream = startEffortStream(canvas as unknown as HTMLCanvasElement, false);
    for (const state of states) stream.set(state);
    if (drawn.length === 0) {
      clock += 40;
      frames.shift()?.(clock);
    }
    stream.stop();
    return drawn.length === 0 ? 0 : 1 - Math.min(...drawn) / 300;
  } finally {
    performance.now = now;
  }
}

test("a bar opened on its highest stop shows the whole stream at once", () => {
  assert.ok(firstPicture([{ edge: 300, on: true }]) > 0.8);
});

test("moving the knob to the highest stop still pours the stream out from the knob", () => {
  assert.ok(firstPicture([{ edge: 200, on: false }, { edge: 300, on: true }]) < 0.3);
});
