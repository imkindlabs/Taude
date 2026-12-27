// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { forkHeads, inFamilies, shownRows } from "../src/features/chat/lib/fork-families.ts";

const row = (id: string, forkedFrom?: string) => ({ id, forkedFrom });
const ids = (rows: readonly { id: string }[]) => rows.map(({ id }) => id).join(" ");
const NONE = new Set<string>();

test("forks stand below their chat, and work in one brings the family up", () => {
  const rows = [row("a"), row("c2", "c"), row("b"), row("c1", "c"), row("c")];
  assert.equal(ids(inFamilies(rows)), "a c c2 c1 b");
});

test("a fork of a fork stands under the same chat, one step in", () => {
  const rows = [row("c3", "c2"), row("c2", "c"), row("c")];
  assert.deepEqual([...forkHeads(rows)], [["c3", "c"], ["c2", "c"]]);
  assert.equal(ids(inFamilies(rows)), "c c3 c2");
});

test("a fork whose chat is not listed stands on its own, and a ring of forks ends", () => {
  assert.equal(forkHeads([row("x", "gone"), row("a")]).size, 0);
  assert.equal(inFamilies([row("a", "b"), row("b", "a")]).length, 2);
});

test("folding hides the forks but never the open chat; the limit counts chats, not forks", () => {
  const rows = inFamilies([row("a"), row("a1", "a"), row("a2", "a"), row("b"), row("c")]);
  assert.equal(ids(shownRows(rows, new Set(["a"]), "b")), "a b c");
  assert.equal(ids(shownRows(rows, new Set(["a"]), "a2")), "a a2 b c");
  assert.equal(ids(shownRows(rows, NONE, null, 2)), "a a1 a2 b");
});
