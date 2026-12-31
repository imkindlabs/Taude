// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { ComeBack } from "../src/hooks/come-back.ts";

const MINUTE = 60_000;

test("a server that falls over is started again at once, then less and less often, and never given up", () => {
  const comeBack = new ComeBack();
  comeBack.up(0);
  assert.deepEqual([1, 2, 3, 4, 5, 6].map(() => comeBack.down(MINUTE)), [2_000, 15_000, 60_000, 300_000, 300_000, 300_000]);
});

test("one that ran for a while starts from the beginning, one that keeps falling does not", () => {
  const comeBack = new ComeBack();
  comeBack.up(0);
  assert.equal(comeBack.down(MINUTE), 2_000);
  comeBack.up(2 * MINUTE);
  comeBack.up(9 * MINUTE);
  assert.equal(comeBack.down(3 * MINUTE), 15_000);
  comeBack.up(4 * MINUTE);
  assert.equal(comeBack.down(14 * MINUTE), 2_000);
});

test("one that never ran leaves time to read why", () => {
  const comeBack = new ComeBack();
  assert.deepEqual([comeBack.down(0), comeBack.down(1), comeBack.down(2)], [60_000, 300_000, 300_000]);
  comeBack.up(3);
  assert.equal(comeBack.down(4), 2_000);
});
