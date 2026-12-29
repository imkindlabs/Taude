// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import { installLocalStorageFake, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
installLocalStorageFake();
const { cleanBranchPrefix, FIX_TRIES, useChatPreferencesStore } = await import(
  "../src/features/chat/stores/chat-preferences-store.ts"
);
const { sortPulls } = await import("../src/features/chat/utils/pulls-over.ts");

test("a branch prefix keeps only what git and the server take", () => {
  assert.equal(cleanBranchPrefix("  my work/ "), "my-work");
  assert.equal(cleanBranchPrefix("-x"), "x");
  assert.equal(cleanBranchPrefix("a//b~^:?*"), "a/b");
  assert.equal(cleanBranchPrefix("команда"), "команда");
  assert.equal(cleanBranchPrefix(`${"a".repeat(39)}/b`), "a".repeat(39));
  assert.equal(cleanBranchPrefix(7), "");
});

test("whatever is cleaned passes the server's own check", async () => {
  const model = await readFile(new URL("../../backend/routes/settings.py", import.meta.url), "utf8");
  const rule = model.match(/branchPrefix: [^\n]*pattern = r"([^"]+)"/)?.[1];
  assert.ok(rule);
  const allowed = new RegExp(rule.replaceAll("\\w", "\\p{L}\\p{N}_"), "u");
  for (const typed of ["", " / ", "a b/c d", "/x/", "--", "a-/b-", "é/ü", "a/-b", "x".repeat(60)]) {
    assert.match(cleanBranchPrefix(typed), allowed, JSON.stringify(typed));
  }
  assert.match(model, /separateCopies: Optional\[Literal\["beside", "inside"\]\]/);
  assert.match(model, /archiveAfterPull: Optional\[bool\]/);
  assert.match(model, /openPulls: Optional\[Literal\["off", "draft", "ready"\]\]/);
  assert.match(model, /fixPulls: Optional\[bool\]/);
});

test("nothing is archived, opened or fixed until the user asks for it", () => {
  const { archiveAfterPull, openPulls, fixPulls } = useChatPreferencesStore.getState();
  assert.deepEqual([archiveAfterPull, openPulls, fixPulls], [false, "off", false]);
});

test("Settings names as many tries as the server makes", async () => {
  const auto = await readFile(new URL("../../backend/core/project_pull_auto.py", import.meta.url), "utf8");
  assert.equal(Number(auto.match(/^TRIES = (\d+)$/m)?.[1]), FIX_TRIES);
});

test("a chat is put away once, when its pull request stops waiting", () => {
  const pulls = { a: { state: "merged" }, b: { state: "open" }, c: { state: "closed" }, d: { state: "merged" } };
  const first = sortPulls(["a", "b", "c", "gone"], pulls, (id: string) => id === "c");
  assert.deepEqual(first, { over: ["a"], waiting: ["b", "c"] });
  // Brought back by hand, it stays: only one that was waiting counts.
  assert.deepEqual(sortPulls(first.waiting, pulls, () => false).over, ["c"]);
  assert.deepEqual(sortPulls(["b"], pulls, () => false).over, []);
});
