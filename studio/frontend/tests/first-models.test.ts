// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import {
  type ComputerMemory,
  type ListedModel,
  fileFit,
  firstModels,
  modelFamily,
  plainModelName,
  runsWell,
} from "../src/features/onboarding/lib/first-models.ts";

const model = (name: string, billions: number, pipelineTag = "image-text-to-text"): ListedModel => ({
  id: `unsloth/${name}`,
  isGguf: true,
  pipelineTag,
  totalParams: billions * 1e9,
});

const POPULAR = [
  model("Big-120B-GGUF", 120),
  model("Draws-7B-GGUF", 7, "text-to-image"),
  model("Qwen3.5-4B-GGUF", 4.2),
  model("Qwen3.5-9B-GGUF", 9),
  model("Unsorted-3B-GGUF", 3, ""),
  model("Qwen3.5-4B-MTP-GGUF", 4.3),
  model("gemma-4-E2B-it-GGUF", 4.6),
  model("Qwen3.5-0.8B-GGUF", 0.8),
];
const card = (gpuGb: number): ComputerMemory => ({ gpuGb, gpuCount: 1, ramGb: 32, shared: false });
const names = (memory: ComputerMemory) => firstModels(POPULAR, memory).map((m) => plainModelName(m.id));

test("the most popular talking models that fit are offered, the strongest first", () => {
  assert.deepEqual(names(card(8)), ["Qwen3.5 9B", "gemma 4 E2B", "Qwen3.5 4B"]);
});

test("a smaller card gets smaller models, a computer without one only quick ones", () => {
  assert.deepEqual(names(card(4)), ["Qwen3.5 4B", "Qwen3.5 0.8B"]);
  assert.deepEqual(names({ gpuGb: 0, gpuCount: 0, ramGb: 16, shared: false }), [
    "gemma 4 E2B",
    "Qwen3.5 4B",
    "Qwen3.5 0.8B",
  ]);
  assert.deepEqual(names({ gpuGb: 0, gpuCount: 0, ramGb: 2, shared: false }), []);
});

test("without a graphics card the RAM decides which file is taken", () => {
  const plain: ComputerMemory = { gpuGb: 0, gpuCount: 0, ramGb: 12, shared: false };
  assert.equal(fileFit(3e9, plain), "ram");
  assert.equal(fileFit(30e9, plain), "oom");
  assert.equal(fileFit(3e9, card(8)), "fits");
  // A card takes only what it holds itself: what spills over answers slowly.
  assert.equal(fileFit(20e9, card(8)), "oom");
});

test("memory shared with the system is never filled up", () => {
  assert.equal(runsWell(9e9, card(8)), true);
  assert.equal(runsWell(9e9, { ...card(8), shared: true }), false);
  assert.equal(runsWell(9e9, { ...card(16), shared: true }), true);
});

test("editions of one model count once and lose their technical endings", () => {
  assert.equal(modelFamily("unsloth/gemma-4-12b-it-qat-GGUF"), modelFamily("unsloth/gemma-4-12B-it-GGUF"));
  assert.notEqual(modelFamily("unsloth/Qwen3.5-4B-GGUF"), modelFamily("unsloth/Qwen3.5-9B-GGUF"));
  assert.equal(plainModelName("unsloth/Qwen3-4B-Instruct-2507-GGUF"), "Qwen3 4B");
});
