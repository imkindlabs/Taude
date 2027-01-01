// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { spokenSoFar } from "../src/features/chat/utils/speech-text.ts";
import { liveAnswer } from "../src/features/chat/voice/live-answer.ts";
import { devicePiece, wordAt } from "../src/features/chat/voice/reading-device-voice.ts";
import { type LiveText, type ReadyPiece, ReadingSession } from "../src/features/chat/voice/reading-session.ts";
import { loudnessOf } from "../src/features/chat/voice/reading-sound.ts";

const settle = () => new Promise((resolve) => setTimeout(resolve, 0));
const after = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

/** A voice of one second per ten letters whose clock the test moves. */
function voice() {
  const made: string[] = [];
  const heard: { text: string; from: number; rate: number; held: boolean; stopped: boolean; clock: number; end: () => void; fail: (e: unknown) => void }[] = [];
  const released: string[] = [];
  return {
    made,
    heard,
    released,
    now: () => heard[heard.length - 1],
    make: async (text: string): Promise<ReadyPiece> => {
      made.push(text);
      return {
        seconds: text.length / 10,
        wave: [0.5],
        release: () => released.push(text),
        start: ({ from, rate }, { ended, failed }) => {
          const one = { text, from, rate, held: false, stopped: false, clock: from, end: ended, fail: failed };
          heard.push(one);
          return {
            at: () => one.clock,
            pause: () => void (one.held = true),
            resume: () => void (one.held = false),
            setRate: (next) => void (one.rate = next),
            stop: () => void (one.stopped = true),
          };
        },
      };
    },
  };
}

function read(text: string | LiveText, v = voice(), instead?: (error: unknown) => Promise<typeof v.make | null>) {
  const log: string[] = [];
  const session = new ReadingSession({
    text, make: v.make, most: 40, rate: 1, volume: 1, instead,
    onStart: () => log.push("start"),
    onEnd: (reason) => log.push(reason),
  });
  session.begin();
  return { session, log, v };
}

const TEXT = "First sentence here. Second sentence is a bit longer. Third one. Fourth and last.";

test("a pause holds the voice and resuming goes on at the same place", async () => {
  const { session, v } = read(TEXT);
  await settle();
  v.now().clock = 1.2;
  session.pause();
  assert.equal(v.now().held, true);
  assert.equal(session.view().phase, "paused");
  assert.equal(session.at(), 1.2);
  session.resume();
  assert.equal(v.now().held, false);
  assert.equal(v.heard.length, 1, "nothing is said again");
  assert.equal(session.view().phase, "playing");
  session.cancel();
});

test("a pause before the first sound keeps it silent until it is resumed", async () => {
  const { session, v } = read(TEXT);
  session.pause();
  await settle();
  assert.equal(v.heard.length, 0);
  session.resume();
  await settle();
  assert.equal(v.heard.length, 1);
  session.cancel();
});

test("moving goes to the piece and the place in it, also while paused", async () => {
  const { session, v } = read(TEXT);
  await settle();
  const [first] = session.view().pieces;
  session.seek(first.seconds + 1);
  await settle();
  assert.equal(v.heard[0].stopped, true);
  assert.equal(v.now().text, "Second sentence is a bit longer.");
  assert.ok(Math.abs(v.now().from - 1) < 0.01);
  session.pause();
  session.seek(0.5);
  await settle();
  assert.equal(v.heard.length, 2, "moving does not start a paused voice");
  assert.ok(Math.abs(session.at() - 0.5) < 0.01);
  session.resume();
  await settle();
  assert.equal(v.now().text, "First sentence here.");
  session.cancel();
});

test("it ends after the last piece, lets go of every sound, and a new speed applies at once", async () => {
  const { session, v, log } = read(TEXT);
  await settle();
  session.setRate(1.5);
  assert.equal(v.now().rate, 1.5);
  for (let i = session.view().pieces.length; i > 0; i--) {
    v.now().end();
    await settle();
  }
  assert.deepEqual(log, ["start", "finished"]);
  assert.deepEqual([...v.released].sort(), [...v.made].sort());
});

test("the sentence that is said follows the clock", async () => {
  const v = voice();
  const session = new ReadingSession({ text: "One. Two words here. And three more.", make: v.make, rate: 1, volume: 1, onStart() {}, onEnd() {} });
  session.begin();
  await settle();
  assert.equal(session.sentence(), "One.");
  v.now().end();
  await settle();
  assert.equal(session.sentence(), "Two words here.");
  v.now().clock = 2.5;
  assert.equal(session.sentence(), "And three more.");
  session.cancel();
});

test("another voice goes on where the first one failed", async () => {
  const other = voice();
  const { v, log } = read(TEXT, voice(), async () => other.make);
  await settle();
  v.now().end();
  await settle();
  v.now().fail(new Error("gone"));
  await settle();
  assert.equal(other.heard[0].text, "Second sentence is a bit longer.");
  assert.deepEqual(log, ["start"]);
});

test("an answer is read while it is being written, and what comes later is not lost", async () => {
  let now = { part: -1, sentences: ["One sentence."] as string[], done: false };
  const { session, v, log } = read({ read: () => now });
  await settle();
  assert.equal(v.now().text, "One sentence.");
  assert.equal(session.view().writing, true);
  v.now().end();
  await settle();
  assert.equal(session.view().phase, "waiting");
  now = { ...now, sentences: ["One sentence.", "Another one."] };
  await after(650);
  assert.equal(v.now().text, "Another one.");
  now = { ...now, sentences: [...now.sentences, "The end."], done: true };
  await after(250);
  v.now().end();
  await settle();
  assert.equal(v.now().text, "The end.");
  v.now().end();
  await settle();
  assert.deepEqual(log, ["start", "finished"]);
  assert.equal(session.view().writing, false);
});

test("a step drops what led up to it, and the answer after it is read", async () => {
  let now = { part: -1, sentences: ["I look at the files first.", "Then I change them."] as string[], done: false };
  const { v, session } = read({ read: () => now });
  await settle();
  now = { part: 3, sentences: [], done: false };
  await after(250);
  v.now().end();
  await settle();
  assert.equal(session.view().phase, "waiting");
  now = { part: 3, sentences: ["It works now."], done: true };
  await after(250);
  assert.equal(v.now().text, "It works now.");
  assert.ok(!v.heard.some((one) => one.text === "Then I change them."));
  session.cancel();
});

test("only whole sentences of an unfinished reply are said; code and tables wait for their end", () => {
  assert.deepEqual(spokenSoFar("Hello there. How are"), ["Hello there."]);
  assert.deepEqual(spokenSoFar("Hello there"), []);
  assert.deepEqual(spokenSoFar("**This is important. And it goes on"), ["This is important."]);
  assert.deepEqual(spokenSoFar("Run this.\n\n```js\nconst a = 1;"), ["Run this."]);
  assert.deepEqual(spokenSoFar("Here it is.\n\n| a | b |\n|---|---|\n| 1 | 2"), ["Here it is."]);
  assert.deepEqual(spokenSoFar("- Milk\n- Bread\n- Butt"), ["Milk.", "Bread."]);
});

test("notes between steps stay silent while it works, the answer does not", () => {
  let parts: { type: string; text?: string }[] = [{ type: "text", text: "Let me look. I" }];
  let done = false;
  const live = liveAnswer(() => ({ content: parts, done }));
  assert.deepEqual(live.read(), { part: -1, sentences: ["Let me look."], done: false });
  parts = [...parts, { type: "tool-call" }, { type: "text", text: "Now the next file. Then" }];
  assert.deepEqual(live.read().sentences, []);
  parts = [...parts.slice(0, 2), { type: "text", text: `${"The total is right again. ".repeat(12)}Done` }];
  assert.equal(live.read().sentences.length, 12);
  parts = [...parts.slice(0, 2), { type: "text", text: "All good." }];
  done = true;
  assert.deepEqual(live.read(), { part: 1, sentences: ["All good."], done: true });
});

test("the device's voice goes on at the word where it was held", () => {
  assert.equal(wordAt("one two three", 6), 4);
  const said: string[] = [];
  let reached = (_: number) => {};
  const piece = devicePiece("one two three four", (text, _rate, told) => {
    said.push(text);
    reached = told.reached;
    return () => {};
  });
  const playing = piece.start({ from: 0, seconds: 18, rate: 1, volume: 1 }, { ended() {}, failed() {} });
  reached(8);
  playing.pause();
  playing.resume();
  assert.deepEqual(said, ["one two three four", "three four"]);
});

test("a silent stretch draws low and a loud one high", () => {
  const sound = new Float32Array(1600);
  for (let i = 800; i < 1600; i++) sound[i] = i % 2 ? 0.5 : -0.5;
  const wave = loudnessOf(sound, 16_000);
  assert.deepEqual([wave.length, wave[0], wave[1]], [2, 0, 1]);
});
