// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import {
  change,
  coverCells,
  coveredBox,
  drawMark,
  EMPTY,
  inkOn,
  isDrawn,
  lineWidth,
  type Mark,
  markedName,
  nextNumber,
  redo,
  straightened,
  tonesOf,
  undo,
} from "../src/features/picture-markup/marks.ts";

const mark = (tool: Mark["tool"], points: Mark["points"], more: Partial<Mark> = {}): Mark => ({
  tool,
  points,
  color: "#ffd60a",
  width: 4,
  ...more,
});

/** Remembers each call and the colour it was made with. */
function paper() {
  const calls: { name: string; args: unknown[]; fill: unknown; stroke: unknown }[] = [];
  const state: Record<string, unknown> = {};
  const ctx = new Proxy(state, {
    get: (_, name: string) =>
      name in state
        ? state[name]
        : (...args: unknown[]) => void calls.push({ name, args, fill: state.fillStyle, stroke: state.strokeStyle }),
    set: (_, name: string, value) => {
      state[name] = value;
      return true;
    },
  });
  return { calls, draw: (each: Mark) => drawMark(ctx as never, each) };
}

test("a solid redaction covers every pixel it touches", () => {
  const { calls, draw } = paper();
  draw(mark("redact", [{ x: 30.7, y: 20.2 }, { x: 10.4, y: 5.9 }], { color: "#000000" }));
  const [cover, ...rest] = calls.filter(({ name }) => /fill|stroke/.test(name));
  assert.deepEqual(rest, []);
  assert.equal(cover.name, "fillRect");
  assert.equal(cover.fill, "#000000");
  assert.deepEqual(cover.args, [10, 5, 21, 16]);
  assert.deepEqual(coveredBox({ x: 1, y: 1 }, { x: 3, y: 3 }), { x: 1, y: 1, width: 2, height: 2 });
});

test("pixels and blur hold nothing of what they cover but two average colours", () => {
  const box = { x: 20, y: 20, width: 160, height: 24 };
  const page = (ink: (x: number, y: number) => boolean) => {
    const data = new Uint8ClampedArray(200 * 60 * 4).fill(255);
    for (let y = 20; y < 44; y++) for (let x = 20; x < 180; x++) if (ink(x, y)) data.fill(0, (y * 200 + x) * 4, (y * 200 + x) * 4 + 3);
    return { data, width: 200, height: 60 };
  };
  // Two different "texts" with as much ink give the same cover, cell for cell.
  const [one, two] = [page((x) => x % 2 === 0), page((x, y) => (x + y) % 2 === 0)].map((each) => tonesOf(each, box));
  assert.deepEqual(one, two);
  assert.deepEqual(coverCells(box, one, 7), coverCells(box, two, 7));
  // A plain page still shows that something is hidden.
  const [base, other] = tonesOf(page(() => false), box);
  assert.ok(Math.abs(base[0] - other[0]) >= 60);

  for (const cover of ["pixels", "blur"] as const) {
    const { calls, draw } = paper();
    draw(mark("redact", [{ x: 20, y: 20 }, { x: 180, y: 44 }], { cover, tones: one, seed: 7 }));
    const fills = calls.filter(({ name }) => name === "fillRect");
    assert.deepEqual(fills[0].args, [20, 20, 160, 24], "the whole box is filled first");
    const area = fills.slice(1).reduce((sum, { args }) => sum + (args[2] as number) * (args[3] as number), 0);
    assert.equal(area, 160 * 24, "the cells leave no gap");
    assert.ok(fills.every(({ fill }) => !String(fill).includes("/")), "nothing see-through");
  }
});

test("the brush hides any shape, a single dab included", () => {
  const { calls, draw } = paper();
  const dab = mark("redact", [{ x: 5, y: 5 }], { cover: "brush", color: "#000000" });
  assert.equal(isDrawn(dab), true);
  draw(dab);
  draw({ ...dab, points: [{ x: 5, y: 5 }, { x: 50, y: 9 }, { x: 80, y: 40 }] });
  assert.deepEqual(calls.filter(({ name }) => /^(fill|stroke)/.test(name)).map(({ name }) => name), ["fill", "stroke"]);
});

test("every step can be undone and redone, clearing included", () => {
  const one = mark("pen", [{ x: 1, y: 1 }]);
  let history = change(change(EMPTY, [one]), []);
  assert.deepEqual(history.marks, []);
  history = undo(history);
  assert.deepEqual(history.marks, [one]);
  assert.deepEqual(undo(undo(history)).marks, []);
  assert.deepEqual(redo(redo(redo(undo(history)))).marks, []);
  assert.deepEqual(change(undo(history), [one, one]).future, []);
});

test("a click without a drag leaves no stray mark", () => {
  const at = { x: 5, y: 5 };
  for (const tool of ["line", "arrow", "rectangle", "ellipse", "redact"] as const) {
    assert.equal(isDrawn(mark(tool, [at])), false);
    assert.equal(isDrawn(mark(tool, [at, { x: 6, y: 6 }])), false);
    assert.equal(isDrawn(mark(tool, [at, { x: 50, y: 6 }])), true);
  }
  assert.equal(isDrawn(mark("pen", [at])), true);
  assert.equal(isDrawn(mark("text", [at], { text: "  " })), false);
  assert.equal(isDrawn(mark("text", [at], { text: "here" })), true);
});

test("every tool draws something, and nothing without a place", () => {
  const points = [{ x: 0, y: 0 }, { x: 60, y: 40 }, { x: 80, y: 10 }];
  for (const tool of ["pen", "line", "arrow", "rectangle", "ellipse", "number", "text"] as const) {
    const { calls, draw } = paper();
    draw(mark(tool, points, { text: "1" }));
    assert.ok(calls.some(({ name }) => /^(fill|stroke)/.test(name)), tool);
    assert.equal(calls.filter(({ name }) => name === "save").length, 1);
    assert.equal(calls.at(-1)?.name, "restore");
    draw(mark(tool, []));
  }
});

test("numbers count up, and stay readable on their colour", () => {
  const placed = [mark("number", [{ x: 0, y: 0 }]), mark("pen", [{ x: 0, y: 0 }])];
  assert.equal(nextNumber([]), "1");
  assert.equal(nextNumber(placed), "2");
  assert.equal(inkOn("#ffd60a"), "#111111");
  assert.equal(inkOn("#111111"), "#ffffff");
});

test("Shift gives straight lines and even shapes", () => {
  const from = { x: 0, y: 0 };
  assert.deepEqual(straightened("rectangle", from, { x: -30, y: 10 }), { x: -30, y: 30 });
  const line = straightened("line", from, { x: 100, y: 8 });
  assert.ok(Math.abs(line.y) < 1e-9 && line.x > 100);
});

test("lines are as thick on a large photo as on a small one, and the name keeps its kind", () => {
  assert.equal(lineWidth(2, { width: 4000, height: 3000 }) / 4000, lineWidth(2, { width: 1000, height: 10 }) / 1000);
  assert.equal(markedName("Screen shot.v2.webp", "image/png"), "Screen shot.v2.png");
  assert.equal(markedName("photo.JPEG", "image/jpeg"), "photo.jpg");
  assert.equal(markedName(".png", "image/png"), "image.png");
});
