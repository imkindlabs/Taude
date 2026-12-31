// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { installLocalStorageFake, readSrc, registerBundlerResolver } from "./helpers/kit.ts";

installLocalStorageFake();
registerBundlerResolver();

const { mayOpenPull } = await import("../src/features/chat/lib/git-actions.ts");

const STATE = {
  branch: "fix/first-price",
  head: "a".repeat(40),
  remoteUrl: "github.com/ada/shop",
  mainBranch: false,
  operation: null,
  incoming: 0,
};
const may = (changes: object) => mayOpenPull({ ...STATE, ...changes } as never);

test("work on its own branch can go into a pull request before it is pushed", () => {
  assert.equal(may({}), true);
  assert.equal(may({ published: false, ahead: 3 }), true);
});

test("the main branch, another host, or an unfinished merge offers none", () => {
  assert.equal(may({ mainBranch: true }), false);
  assert.equal(may({ remoteUrl: "gitlab.com/ada/shop" }), false);
  assert.equal(may({ remoteUrl: null }), false);
  assert.equal(may({ operation: "merge" }), false);
  assert.equal(may({ incoming: 2 }), false);
  assert.equal(may({ head: null }), false);
});

test("merging asks first, and names the branch it goes into", () => {
  const dialog = readSrc("features/github/pull-request-dialog.tsx");
  assert.match(dialog, /onClick=\{\(\) => setAsking\(true\)\}/);
  assert.match(dialog, /t\("github\.pull\.mergeInto", \{ base: pull\.base/);
});
