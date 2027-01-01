// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

import { sizeForRatio } from "../src/features/images/image-size.ts";
import {
  WALL_GAP,
  groupImages,
  imagesView,
  balancedRows,
  justifyRows,
  neighbourId,
  runStepLabel,
} from "../src/features/images/lib/image-wall.ts";

const read = (path: string) =>
  readFileSync(new URL(`../src/${path}`, import.meta.url), "utf8").replaceAll("\r\n", "\n");
const page = read("features/images/images-page.tsx");

test("Create has the wall, the other modes their stage, and an opened image covers either", () => {
  assert.equal(imagesView("create", false, true), "wall");
  assert.equal(imagesView("create", true, true), "image");
  // The open image was deleted and none is left.
  assert.equal(imagesView("create", true, false), "wall");
  for (const workflow of ["edit", "transform", "inpaint", "extend", "upscale", "reference"] as const) {
    assert.equal(imagesView(workflow, false, true), "work", workflow);
    assert.equal(imagesView(workflow, true, true), "image", workflow);
    assert.equal(imagesView(workflow, true, false), "work", workflow);
  }
});

const NOW = new Date(2026, 5, 20, 15).getTime();
const at = (day: number, hour: number, month = 5) => new Date(2026, month, day, hour).getTime() / 1000;

test("images stand under their day, newest day first, pinned ones above", () => {
  const images = [
    { id: "pinned", created_at: at(2, 9, 2), pinned: true },
    { id: "b", created_at: at(20, 12) },
    { id: "a", created_at: at(20, 8) },
    { id: "moved", created_at: at(2, 9, 2) },
    { id: "y", created_at: at(19, 23) },
    { id: "w", created_at: at(16, 10) },
  ];
  const groups = groupImages(images, { now: NOW });
  assert.deepEqual(
    groups.map((group) => [group.key, group.items.map((image) => image.id)]),
    [
      ["pinned", ["pinned"]],
      ["today", ["b", "a"]],
      ["yesterday", ["y"]],
      ["week", ["w"]],
      ["older:2026-2", ["moved"]],
    ],
  );
});

test("a running image has its place under today, also before today's first image", () => {
  const images = [{ id: "y", created_at: at(19, 23) }];
  assert.deepEqual(groupImages(images, { now: NOW }).map((group) => group.key), ["yesterday"]);
  assert.deepEqual(groupImages(images, { now: NOW, running: true }).map((group) => group.key), ["today", "yesterday"]);
  assert.deepEqual(groupImages([], { now: NOW, running: true }).map((group) => group.items), [[]]);
});

test("rows reach both edges, keep the proportions and share one height", () => {
  const width = 1000;
  const ratios = [1.5, 0.7, 1, 1.78, 1, 0.66, 1.5, 1, 1.33, 1.78, 0.7];
  const { boxes, height } = justifyRows(ratios, width, 200);
  assert.equal(boxes.length, ratios.length);
  const rows = Map.groupBy(boxes, (box) => box.top);
  const last = Math.max(...rows.keys());
  for (const [top, row] of rows) {
    assert.ok(row.every((box) => box.height === row[0].height));
    const end = row.at(-1)!;
    assert.ok(end.left + end.width <= width + 0.01);
    if (top !== last) assert.ok(Math.abs(end.left + end.width - width) < 0.01);
    row.slice(1).forEach((box, i) => assert.ok(Math.abs(box.left - (row[i].left + row[i].width) - WALL_GAP) < 0.01));
  }
  boxes.forEach((box, i) => assert.ok(Math.abs(box.width / box.height - ratios[i]) < 0.01));
  assert.ok(Math.abs(height - (last + rows.get(last)![0].height)) < 0.01);
});

test("a short last row is not blown up, and odd sizes do not break a row", () => {
  const one = justifyRows([1], 1000, 200).boxes[0];
  assert.deepEqual([one.width, one.height], [200, 200]);
  const { boxes } = justifyRows([Number.NaN, 0, 30, 0.01], 600, 200);
  assert.ok(boxes.every((box) => box.width > 0 && box.height > 0 && box.left + box.width <= 600.01));
  assert.deepEqual(justifyRows([], 600), { boxes: [], height: 0 });
  assert.deepEqual(justifyRows([1, 2], 0), { boxes: [], height: 0 });
});

test("arrow keys stop at both ends", () => {
  const images = [{ id: "a" }, { id: "b" }, { id: "c" }];
  assert.equal(neighbourId(images, "a", 1), "b");
  assert.equal(neighbourId(images, "c", 1), null);
  assert.equal(neighbourId(images, "a", -1), null);
  assert.equal(neighbourId(images, "gone", 1), null);
});

test("the running tile says what happens, and no step 0", () => {
  const t = (key: string, values?: Record<string, unknown>) => `${key.split(".").pop()}${values ? JSON.stringify(values) : ""}`;
  assert.equal(runStepLabel(null, t), "runStarting");
  assert.equal(runStepLabel({ step: 0, total_steps: 8 }, t), "runStarting");
  assert.equal(runStepLabel({ step: 3, total_steps: 8, phase: "denoise" }, t), 'runStep{"step":3,"total":8}');
  assert.equal(runStepLabel({ step: 8, total_steps: 8, phase: "decode" }, t), "runFinishing");
  assert.equal(runStepLabel({ step: 0, total_steps: 8, phase: "encode" }, t), "runReading");
});

test("a ratio keeps the longer side, so going back and forth ends at the same size", () => {
  const square = { width: 1024, height: 1024 };
  const wide = sizeForRatio([16, 9], false, square);
  assert.deepEqual(wide, { width: 1024, height: 576 });
  const tall = sizeForRatio([16, 9], true, wide);
  assert.deepEqual(tall, { width: 576, height: 1024 });
  assert.deepEqual(sizeForRatio([1, 1], false, tall), square);
  const limits = { multiple: 32, maxSide: 1000, maxPixels: 1000 * 1000 };
  assert.deepEqual(sizeForRatio([3, 2], false, { width: 2048, height: 100 }, limits), { width: 992, height: 672 });
});

test("the settings button remembers its column, which is closed by default", () => {
  assert.ok(page.includes('usePersistedToggle("unsloth_images_settings_open")'));
  assert.match(page, /aria-pressed=\{settingsOpen\}[\s\S]{0,120}onClick=\{\(\) => setSettingsOpen\(!settingsOpen\)\}/);
  assert.match(page, /\{settingsOpen && \(\s*<div\s*data-tour="images-settings"/);
});

test("the box writes the state the form holds", () => {
  const box = page.slice(page.indexOf("<ImagePromptBox"), page.indexOf("<ImageTopBar"));
  for (const wire of ["prompt={prompt}", "onPrompt={setPrompt}", "onPaste={onPromptPaste}", "canSend={canSend}", "onSend={sendNow}", "size={ownSize ? { width, height } : null}", "setBatchSize(next);"]) {
    assert.ok(box.includes(wire), wire);
  }
  // One prompt field on the page: the settings column has none of its own.
  assert.ok(!page.includes("DeferredTextarea"));
});

test("the wall draws thumbnails only and loads no full-size image", () => {
  const wall = page.slice(page.indexOf("<ImageWall"), page.indexOf("<ImageTopBar"));
  assert.ok(wall.includes("thumbs={thumbById}") && !wall.includes("srcById"));
  assert.ok(page.includes('if (!selected || view !== "image") return;'));
  assert.ok(page.includes('if (viewRef.current === "image") visibleImages.forEach((image) => void ensureSrc(image));'));
  assert.ok(page.includes('if (initialSelection && viewRef.current === "image") await ensureSrc(initialSelection);'));
  // The tile's menu does not wait for the pointer.
  assert.match(read("features/images/image-wall.tsx"), /<GalleryItemMenu\s*variant="overlay"\s*alwaysShown=\{true\}/);
});

test("no image of a request is left alone below the others", () => {
  const rows = (ratios: number[], width: number) => {
    const tops = balancedRows(ratios, width, Math.min(280, Math.max(160, width / 3))).boxes.map((box) => box.top);
    return [...new Set(tops)].map((top) => tops.filter((one) => one === top).length);
  };
  for (const width of [560, 700, 900, 1100]) {
    for (const ratio of [1, 1.5, 0.66]) {
      for (const count of [2, 3, 4, 5, 6, 8]) {
        const placed = rows(Array.from({ length: count }, () => ratio), width);
        assert.equal(placed.reduce((sum, one) => sum + one, 0), count);
        if (count === 4 || count === 8) assert.ok(placed.length === 1 || (placed.at(-1) ?? 0) > 1, `${count} of ${ratio} at ${width}: ${placed}`);
      }
    }
  }
  assert.deepEqual(rows([1, 1, 1, 1], 700), [4]);
});
