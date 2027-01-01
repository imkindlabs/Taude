// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { existsSync } from "node:fs";
import test from "node:test";

import { groupRuns, shortModelName } from "../src/features/images/lib/image-runs.ts";
import { ratioKey, ratioName } from "../src/features/images/lib/image-shape.ts";
import { IMAGE_STYLES, STYLE_IDS, splitStyle, takesStyle, withStyle } from "../src/features/images/lib/image-styles.ts";
import { WORKFLOW_TABS } from "../src/features/images/workflows.ts";
import { readSrc } from "./helpers/kit.ts";

test("a style is added once and comes off again, so the box shows the user's own words", () => {
  for (const style of STYLE_IDS) {
    const sent = withStyle("A red fox.", style);
    assert.equal(sent, `A red fox, ${IMAGE_STYLES[style]}`);
    assert.equal(withStyle(sent, style), sent);
    assert.deepEqual(splitStyle(sent), { text: "A red fox", style });
  }
  assert.equal(withStyle("  a fox ", null), "a fox");
  assert.equal(withStyle("", "photo"), "");
  assert.equal(withStyle('{"scene": "a fox"}', "photo"), '{"scene": "a fox"}');
  assert.deepEqual(splitStyle("a fox, in oil"), { text: "a fox, in oil", style: null });
});

test("only modes that make a new look take a style", () => {
  const styled = WORKFLOW_TABS.map((tab) => tab.id).filter(takesStyle);
  assert.deepEqual(styled.toSorted(), ["create", "edit", "reference", "transform"]);
});

test("every style and every example has its picture", () => {
  const picture = (path: string) => existsSync(new URL(`../public/${path}.webp`, import.meta.url));
  assert.deepEqual(STYLE_IDS.filter((id) => !picture(`image-styles/${id}`)), []);
  const ideas = [...readSrc("features/images/image-prompt-box.tsx").matchAll(/\{ id: "(\w+)", style: /g)].map((match) => match[1]);
  assert.equal(ideas.length, 6);
  assert.deepEqual(ideas.filter((id) => !picture(`image-ideas/${id}`)), []);
});

const image = (id: string, prompt: string, created_at: number, more = {}) => ({ id, prompt, created_at, model: "m", workflow: "txt2img", ...more });

test("images from one request stand together, and another model, mode or day starts a new one", () => {
  const images = [
    image("e", "a fox", 5000),
    image("d", "a fox", 4990),
    image("c", "a fox", 4980, { model: "other" }),
    image("b", "a fox", 4970, { model: "other", workflow: "edit" }),
    image("a", "a fox", 100, { model: "other", workflow: "edit" }),
  ];
  assert.deepEqual(groupRuns(images).map((run) => run.images.map((one) => one.id)), [["e", "d"], ["c"], ["b"], ["a"]]);
  // The key stays when a further image joins at the front.
  assert.equal(groupRuns([image("f", "a fox", 5010), ...images])[0].key, groupRuns(images)[0].key);
});

test("the running request joins its images, or stands first on its own", () => {
  const images = [image("a", "a fox", 1000)];
  assert.deepEqual(groupRuns(images, "a fox", 1100).map((run) => [run.key, run.running]), [["a", true]]);
  assert.deepEqual(groupRuns(images, "a fox", 9000).map((run) => [run.key, run.running]), [["running", true], ["a", false]]);
  assert.deepEqual(groupRuns(images, "a cat", 1100).map((run) => run.images.length), [0, 1]);
  assert.deepEqual(groupRuns([], "a cat", 1100).map((run) => run.running), [true]);
});

test("a shape is named as people say it, also after a model rounded the sides", () => {
  assert.equal(ratioName(1344, 752), "16:9");
  assert.equal(ratioName(752, 1344), "9:16");
  assert.equal(ratioName(1024, 1024), "1:1");
  assert.equal(ratioName(1000, 100), "1000 × 100");
  assert.equal(ratioKey(1216, 832), "3:2");
  assert.equal(shortModelName("unsloth/FLUX.2-klein-4B-GGUF"), "FLUX.2-klein-4B");
  assert.equal(shortModelName("C:\\models\\my.model.gguf"), "my.model");
  assert.equal(shortModelName(null), "");
});
