// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import test from "node:test";

import { readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();

const { HUSH_SECONDS, along, hushPose } = await import("../src/components/hush-pose.ts");
const { joinLines } = await import("../src/features/chat/utils/redact-chat.ts");

const rest = {
  st: 0, sx: 1, sy: 1, hair: [2, 4, 3, 1], face: { k: "eyes" }, mouth: { k: "smirk" },
  hl: [-7.5, -4, 1] as [number, number, number], hr: [7.5, -4, 1] as [number, number, number],
};

test("the bar comes after he has looked both ways, and stays", () => {
  assert.equal(hushPose(0, rest).gag, undefined);
  assert.ok((hushPose(0.7, rest).face.x ?? 0) < -1, "looks left first");
  assert.ok((hushPose(1.4, rest).face.x ?? 0) > 1, "then right");
  assert.ok((hushPose(1.76, rest).gag ?? 0) < -14, "drops from above the picture");
  for (const t of [2.6, HUSH_SECONDS, 20, 400]) assert.ok(Math.abs(hushPose(t, rest).gag ?? 99) < 0.6, `off his mouth at ${t}`);
});

test("no part of the act jumps", () => {
  for (let t = 0; t < 12; t += 1 / 60) {
    const a = hushPose(t, rest);
    const b = hushPose(t + 1 / 60, rest);
    assert.ok(Math.abs(a.st - b.st) < 1.2, `body at ${t}`);
    assert.ok(Math.abs(a.hl[0] - b.hl[0]) < 0.6, `hands at ${t}`);
  }
});

test("a value rests before its first point and after its last", () => {
  assert.equal(along(-1, [[0, 2], [1, 4]]), 2);
  assert.equal(along(5, [[0, 2], [1, 4]]), 4);
  assert.equal(along(0.5, [[0, 2], [1, 4]]), 3);
});

test("words of one line share a bar, other lines and far columns don't", () => {
  const word = (left: number, top: number, width = 40) => ({ left, top, right: left + width, bottom: top + 20 });
  assert.deepEqual(joinLines([word(50, 0), word(0, 1)]), [{ left: 0, top: 0, right: 90, bottom: 21 }]);
  assert.equal(joinLines([word(0, 0), word(0, 26)]).length, 2);
  assert.equal(joinLines([word(0, 0), word(300, 0)]).length, 2);
});

test("every pose of the mascot has a still that shows something", () => {
  // Some shipped fully transparent once: whoever has motion reduced saw nothing.
  const folder = new URL("../public/bleep/", import.meta.url);
  for (const name of readdirSync(folder)) assert.ok(statSync(new URL(name, folder)).size > 600, `${name} looks empty`);
  assert.ok(readFileSync(new URL("hush.webp", folder)).length > 600);
});

test("a temporary chat is left by blacking it out, from the button, the menu and the keys", () => {
  assert.match(readSrc("features/chat/components/chat-header-menu.tsx"), /temporary \? \(\) => redactThen\(onToggle\) : onToggle/);
  assert.match(readSrc("features/chat/components/temporary-chat-save.tsx"), /onSelect=\{\(\) => redactThen\(onDiscard\)\}/);
  assert.match(readSrc("app/routes/__root.tsx"), /redactThen\(\(\) => startNewChat\(\{ standalone: true, incognito: false \}\)\)/);
});
