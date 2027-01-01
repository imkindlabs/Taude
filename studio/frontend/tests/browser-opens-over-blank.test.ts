// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { register } from "node:module";
import { beforeEach, test } from "node:test";

// A file or link opened from the chat takes the place of the empty tab the panel started with.
register("./helpers/browser-store-resolver.mjs", import.meta.url);
const { chatTabs, currentEntry, useBrowserStore } = await import("../src/features/browser/store.ts");

const store = () => useBrowserStore.getState();
const kinds = () => chatTabs(store()).map((tab) => currentEntry(tab).kind);
const openFile = (name: string) => store().openFile({ blob: new Blob(["x"]), name, contentType: "text/plain", key: name });

beforeEach(() => {
  for (const tab of chatTabs(store())) store().closeTab(tab.id);
});

test("a file replaces the unused tab in front and is the one shown", () => {
  store().newTab();
  openFile("prices.py");
  assert.deepEqual(kinds(), ["file"]);
  assert.equal(store().activeTabId, chatTabs(store())[0].id);
  assert.equal(store().open, true);
});

test("a second file opens beside the first", () => {
  openFile("a.txt");
  openFile("b.txt");
  assert.deepEqual(kinds(), ["file", "file"]);
});

test("a link from the chat replaces it too, one asked for in a new tab does not", () => {
  store().newTab();
  store().openUrl("https://one.example/");
  assert.deepEqual(kinds(), ["web"]);
  store().newTab();
  store().openUrl("https://two.example/", { newTab: true });
  assert.deepEqual(kinds(), ["web", "newtab", "web"]);
});

test("a tab the person is about to type an address into stays", () => {
  store().openBrowser();
  openFile("prices.py");
  assert.deepEqual(kinds(), ["newtab", "file"]);
});
