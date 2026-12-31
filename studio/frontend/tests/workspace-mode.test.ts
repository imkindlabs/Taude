// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { readSrc } from "./helpers/kit.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

const { placeSide } = loadWithStubs<{
  placeSide: (
    place: Record<string, unknown>,
    isCode: (id: string) => boolean,
    projectOf: (id: string) => string | null | undefined,
  ) => "chat" | "code" | null;
}>(new URL("../src/features/chat/stores/workspace-mode-store.ts", import.meta.url), {
  react: {},
  zustand: { create: () => () => () => {} },
  "zustand/middleware": { persist: () => () => {} },
});

const side = (place: Record<string, unknown>) =>
  placeSide(
    place,
    (id) => id === "folder",
    (id) => ({ coding: "folder", grouped: "group", loose: null })[id],
  );

test("a chat belongs to the side its project is on, with or without the project in the address", () => {
  assert.equal(side({ thread: "coding" }), "code");
  assert.equal(side({ thread: "coding", project: "folder" }), "code");
  assert.equal(side({ project: "folder", new: "1" }), "code");
  assert.equal(side({ thread: "loose" }), "chat");
  assert.equal(side({ thread: "grouped" }), "chat");
  assert.equal(side({ project: "group" }), "chat");
});

test("a blank chat, or one not in the loaded list, fits either side", () => {
  assert.equal(side({ thread: "not loaded" }), null);
  assert.equal(side({}), null);
  assert.equal(side({ new: "1" }), null);
});

test("the switch files the address under its own side and never opens the other side's", () => {
  const sidebar = readSrc("components/app-sidebar.tsx");
  assert.match(sidebar, /modes\.leave\(sideOf\(search\) \?\? modes\.mode, search\);/);
  assert.match(sidebar, /if \(place && !blank && \(sideOf\(place\) \?\? next\) === next\) \{/);
});
