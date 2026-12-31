// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import * as library from "@hugeicons/core-free-icons";

import { readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
const { outAt, partsOf } = await import("../src/lib/moving-icons.ts");

type Drawing = readonly (readonly [string, Record<string, string>])[];
const shapes = (drawing: Drawing) => drawing.map(([tag, { d }]) => ({ tag, d: d ?? null }));
const icon = (name: string) => shapes((library as unknown as Record<string, Drawing>)[name]);

test("the signs people see most have a movement for their parts, and never one part too many", () => {
  for (const name of [
    "PencilEdit02Icon", "Search01Icon", "Message01Icon", "CodeIcon", "Folder01Icon", "Image01Icon", "Image02Icon",
    "Settings01Icon", "Clock01Icon", "Download01Icon", "Upload01Icon", "Delete02Icon", "InternetIcon", "ArchiveIcon",
    "CheckListIcon", "MoreHorizontalIcon", "Edit03Icon", "ArrowUp02Icon", "BubbleChatIcon", "Cancel01Icon",
  ]) {
    const parts = partsOf(icon(name));
    assert.ok(parts?.some(Boolean), `${name} stands still`);
    assert.ok(parts.length <= icon(name).length, name);
  }
  assert.equal(partsOf([{ tag: "circle", d: null }, { tag: "circle", d: null }, { tag: "circle", d: null }])?.length, 3);
  assert.equal(partsOf(icon("GithubIcon")), null);
});

test("a part starts and ends where the sign has it, and springs a little past on the way back", () => {
  assert.equal(outAt(0), 0);
  assert.ok(Math.abs(outAt(0.09) - 1) < 1e-9);
  assert.equal(outAt(2), 0);
  const back = Array.from({ length: 60 }, (_, step) => outAt(0.09 + step / 90));
  assert.ok(Math.min(...back) < -0.05 && Math.min(...back) > -0.2);
  assert.ok(Math.abs(back.at(-1) ?? 1) < 0.02);
});

test("every table entry is told apart by its first letters", () => {
  const starts = [...readSrc("lib/moving-icons.ts").matchAll(/^ {2}\["([^"]+)", /gm)].map(([, line]) => line.slice(0, 11));
  assert.ok(starts.length > 50);
  assert.equal(new Set(starts).size, starts.length);
});
