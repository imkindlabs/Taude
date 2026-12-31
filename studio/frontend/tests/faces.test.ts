// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { existsSync, readFileSync, readdirSync } from "node:fs";
import { test } from "node:test";

import { FACES, facePath } from "../src/features/profile/faces.ts";
import { SLOTH_AVATARS, currentAvatar } from "../src/features/profile/sloth-avatars.ts";
import { en } from "../src/i18n/locales/en.ts";

const open = (path: string) => new URL(`../public/${path}`, import.meta.url);

test("each face is drawn, named and free of anything a picture need not have", () => {
  assert.deepEqual(readdirSync(open("faces")).sort(), FACES.map((face) => `${face}.svg`).sort());
  assert.deepEqual(Object.keys(en.settings.profile.faces), [...FACES]);
  for (const face of FACES) {
    const drawing = readFileSync(open(facePath(face)), "utf8");
    assert.match(drawing, /^<svg [^>]+>(?:<path fill="#[0-9a-f]{6}" d="[MHhvz0-9 -]+"\/>)+<\/svg>\n$/, face);
  }
});

test("the mascot's pictures exist", () => {
  for (const path of SLOTH_AVATARS) assert.ok(existsSync(open(path)), path);
});

test("a picture of the mascot before the bat becomes one of his", () => {
  assert.equal(currentAvatar("/bleep/rude.webp"), "/bat/evil-smile.webp");
  assert.equal(currentAvatar("/studio/bleep/plug.webp"), "/studio/bat/hello.webp");
  for (const other of ["/faces/fox.svg", "/bat/look.webp", "data:image/webp;base64,bleep/idle.webp="]) assert.equal(currentAvatar(other), other);
  for (const pose of ["idle", "sleep", "fuse", "yell"]) assert.ok(SLOTH_AVATARS.includes(currentAvatar(`bleep/${pose}.webp`)), pose);
});
