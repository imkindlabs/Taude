// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { existsSync, readFileSync, statSync } from "node:fs";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";

const SERVER = readFileSync(new URL("../../backend/core/inference/natural_voice.py", import.meta.url), "utf8");

test("every natural voice can be heard before it is downloaded", () => {
  const pocket = [...SERVER.matchAll(/\("([A-Z][a-z]+)", (?:True|False)\)/g)].map((found) => found[1].toLowerCase());
  assert.ok(pocket.length >= 8);
  const others = ["f", "m"].flatMap((kind) => [1, 2, 3, 4, 5].map((number) => `${kind}${number}`));
  for (const voice of [...pocket, ...others]) {
    const clip = new URL(`../public/voices/${voice}.mp3`, import.meta.url);
    assert.ok(existsSync(clip), `${voice} has no clip`);
    assert.ok(statSync(clip).size < 40_000, `${voice}'s clip is too large to ship`);
  }
});

test("a voice is only heard after a press, and picking one is a separate press", () => {
  const picker = readSrc("components/voice-picker.tsx");
  assert.deepEqual(
    [...picker.matchAll(/preview\.toggle\(/g)].length,
    1,
    "something besides the play button starts a voice",
  );
  assert.match(picker, /onClick=\{\(\) => preview\.toggle\(id, start\)\}/);
  assert.match(picker, /role="radio"[\s\S]{0,160}onPick\(voice\.id\)/);
});
