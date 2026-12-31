// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { loadWithStubs } from "./helpers/module-stubs.ts";

const { nextCheckMs } = loadWithStubs<{ nextCheckMs: (file?: object) => number | null }>(
  new URL("../src/features/chat/stores/start-files-store.ts", import.meta.url),
  { react: { useEffect: () => {} }, zustand: { create: () => () => null }, "../api/start-files-api": {} },
);

test("a connection without a start file costs no polling", () => {
  assert.equal(nextCheckMs(undefined), null);
});

test("a model on its way is looked at more often than one that is up", () => {
  const starting = nextCheckMs({ state: "starting" }) ?? 0;
  assert.ok(starting > 0 && starting < (nextCheckMs({ state: "running" }) ?? 0));
});

test("the changes view lists its files on the left", () => {
  const panel = readFileSync(new URL("../src/features/chat/components/edits-panel.tsx", import.meta.url), "utf8");
  assert.ok(panel.indexOf("<FileList files") < panel.indexOf("ref={listRef}"));
});
