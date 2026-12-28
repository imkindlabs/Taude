// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { fillOf, keyedValue } from "../src/components/ui/box-slider-math.ts";
import { snapSliderToStep } from "../src/lib/snap-to-step.ts";

const range = { min: 0, max: 2, step: 0.01 };

test("the box is as full as the value is far, and never more than full", () => {
  assert.equal(fillOf(0, range), 0);
  assert.equal(fillOf(1, range), 0.5);
  assert.equal(fillOf(3, range), 1);
  assert.equal(fillOf(-1, range), 0);
  assert.equal(fillOf(5, { min: 5, max: 5, step: 1 }), 0);
});

test("keys move by a step, with Shift or a page key by ten, and mirrored where text runs from the right", () => {
  const go = (key: string, big = false, mirrored = false) =>
    snapSliderToStep(keyedValue(key, 0.6, range, big, mirrored) ?? Number.NaN, range.step, range.min, range.max);
  assert.equal(go("ArrowRight"), 0.61);
  assert.equal(go("ArrowLeft"), 0.59);
  assert.equal(go("ArrowUp", true), 0.7);
  assert.equal(go("PageDown"), 0.5);
  assert.equal(go("ArrowRight", false, true), 0.59);
  assert.equal(go("ArrowUp", false, true), 0.61);
  assert.equal(go("Home"), 0);
  assert.equal(go("End"), 2);
  assert.equal(keyedValue("Tab", 0.6, range, false, false), null);
});
