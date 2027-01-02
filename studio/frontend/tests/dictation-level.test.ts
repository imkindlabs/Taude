// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test, { mock } from "node:test";

let level = 0;
let frame: () => void = () => {};
class FakeContext {
  state = "running";
  destination = {};
  createMediaStreamSource = () => ({ connect() {}, disconnect() {} });
  createGain = () => ({ gain: { value: 1 }, connect() {}, disconnect() {} });
  createAnalyser = () => ({
    fftSize: 8,
    frequencyBinCount: 4,
    connect() {},
    disconnect() {},
    getFloatTimeDomainData: (data: Float32Array) => data.fill(level),
  });
  resume = async () => {};
  close = async () => {};
}
const host = {
  AudioContext: FakeContext as unknown,
  requestAnimationFrame: (run: () => void) => {
    frame = run;
    return 1;
  },
  cancelAnimationFrame() {},
  setInterval: (run: () => void) => {
    frame = run;
    return 1;
  },
  clearInterval() {},
};
for (const [name, value] of Object.entries({ window: host, ...host }))
  if (name !== "setInterval" && name !== "clearInterval")
    Object.defineProperty(globalThis, name, { value, configurable: true });

const { startDictationLevelMeter } = await import(
  "../src/features/chat/adapters/dictation-level.ts"
);
const stream = {} as MediaStream;

test("the microphone counts as listening when sound arrives, and only once", () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    let heard = 0;
    level = 0;
    const stop = startDictationLevelMeter(stream, undefined, () => (heard += 1));
    frame();
    assert.equal(heard, 0);
    // The faintest hiss will do: a microphone that is still waking up sends exact zeros.
    level = 0.00002;
    frame();
    frame();
    mock.timers.tick(5_000);
    assert.equal(heard, 1);
    stop();
  } finally {
    mock.timers.reset();
  }
});

test("a muted microphone does not stay at starting for ever, and a stopped one says nothing", () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    let heard = 0;
    level = 0;
    startDictationLevelMeter(stream, undefined, () => (heard += 1));
    mock.timers.tick(1_500);
    assert.equal(heard, 1);
    startDictationLevelMeter(stream, undefined, () => (heard += 1))();
    mock.timers.tick(5_000);
    assert.equal(heard, 1);
  } finally {
    mock.timers.reset();
  }
});

test("without Web Audio the recording counts at once", () => {
  host.AudioContext = undefined;
  let heard = 0;
  startDictationLevelMeter(stream, undefined, () => (heard += 1));
  assert.equal(heard, 1);
});
