// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { ACTS, type BatAct, type Block, STAGE, TALL, baseOf, blocks, lengthOf, palette, stillOf } from "../src/assets/bat.js";

const paint = (list: Block[]) => {
  const stage = new Uint8Array(STAGE.width * STAGE.height);
  for (const [x, y, width, height, colour] of list)
    for (let row = y; row < y + height; row++) stage.fill(colour, row * STAGE.width + x, row * STAGE.width + x + width);
  return stage;
};
const different = (a: Uint8Array, b: Uint8Array) => a.reduce((sum, colour, at) => sum + Number(colour !== b[at]), 0);

test("both sides of the bat stay on the stage and have a colour for every block", () => {
  for (const act of ACTS)
    for (const evil of [false, true])
      for (let shot = 0; shot < lengthOf(act) * STAGE.fps; shot += 3) {
        const list = blocks(act, shot / STAGE.fps, evil);
        assert.ok(list.length > 10, `${act} at ${shot}`);
        for (const [x, y, width, height, colour] of list) {
          assert.ok(x >= 0 && y >= 0 && x + width <= STAGE.width && y + height <= STAGE.height, `${act} at ${shot}`);
          for (const dark of [false, true]) assert.match(palette(dark)[colour], /^#[0-9A-F]{6}$/i);
        }
      }
});

test("an act starts again where it ended", () => {
  for (const act of ACTS.filter((one: BatAct) => !["flip", "nap", "wake", "heard", "lost"].includes(one)))
    for (const evil of [false, true]) {
      const at = (shot: number) => paint(blocks(act, shot / STAGE.fps, evil));
      const last = Math.round(lengthOf(act) * STAGE.fps) - 1;
      let most = 0;
      for (let shot = 1; shot <= last; shot++) most = Math.max(most, different(at(shot - 1), at(shot)));
      assert.ok(different(at(last), at(0)) <= most, act);
    }
});

test("woken by a pull he calls, and hears or waits from the same place", () => {
  for (const evil of [false, true]) {
    const at = (act: BatAct, shot: number) => paint(blocks(act, shot / STAGE.fps, evil));
    const last = (act: BatAct) => at(act, Math.round(lengthOf(act) * STAGE.fps) - 1);
    // A wing that moves by one step changes about this much.
    for (const [from, to] of [["wake", "call"], ["call", "heard"], ["call", "lost"]] as const) assert.ok(different(last(from), at(to, 0)) < 170, `${from} to ${to}`);
  }
});

test("after his nap he stands as he does when nothing is going on", () => {
  for (const evil of [false, true]) {
    const last = paint(blocks("nap", lengthOf("nap") - 1 / STAGE.fps, evil));
    assert.ok(different(last, paint(blocks("idle", 0, evil))) < 60);
  }
});

test("when nothing may move he stands in his square and shows himself", () => {
  for (const act of ACTS) {
    const from = STAGE.height - STAGE.floor - baseOf(act) - TALL;
    const inside = blocks(act, stillOf(act)).filter(([, y, , height]) => y + height > from && y < from + TALL);
    assert.ok(inside.length > 10, act);
  }
});
