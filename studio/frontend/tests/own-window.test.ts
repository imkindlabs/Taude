// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { setImmediate as nextTurn } from "node:timers/promises";

import { type WindowRequest, askMainWindow, chatOfName, hearChatWindows, nameOfChat } from "../src/lib/own-window.ts";

const read = (path: string) => readFileSync(new URL(path, import.meta.url), "utf8");

test("a window is a chat's own by its name only", () => {
  assert.equal(chatOfName("chat-0b2ba0b0-6dfb"), "0b2ba0b0-6dfb");
  for (const name of ["", "main", "chat-", "chat-a/b", "my-chat-1", `chat-${"a".repeat(65)}`]) {
    assert.equal(chatOfName(name), null, name);
  }
  assert.equal(nameOfChat("a_b-1"), "chat-a_b-1");
  assert.equal(nameOfChat("a b"), null);
});

test("the window program and the page name a chat's window alike", () => {
  const rust = read("../../src-tauri/src/chat_window.rs");
  assert.match(rust, /const PREFIX: &str = "chat-";/);
  assert.match(rust, /\(1\.\.=64\)\.contains\(&id\.len\(\)\)/);
});

test("the main window hears pages and settings, and never opens another site", async () => {
  const heard: WindowRequest[] = [];
  const stop = hearChatWindows((asked) => heard.push(asked));
  const raw = new BroadcastChannel("taude-windows");
  for (const wrong of [null, {}, { go: "https://a.example" }, { go: "//a.example" }, { go: "/\\a.example" }, { settings: 1 }]) {
    raw.postMessage(wrong);
  }
  askMainWindow({ go: "/library" });
  askMainWindow({ settings: "general", entry: { label: "Theme" } });
  for (let i = 0; i < 50 && heard.length < 2; i++) await nextTurn();
  stop();
  raw.close();
  assert.deepEqual(heard, [{ go: "/library" }, { settings: "general", entry: { label: "Theme" } }]);
});

test("a chat window may do to itself what the app's title bar and this feature do", () => {
  const granted: unknown[] = JSON.parse(read("../../src-tauri/capabilities/chat-window.json")).permissions;
  const own = ["close", "minimize", "set-focus", "set-title", "show", "start-dragging", "start-resize-dragging", "toggle-maximize"];
  for (const right of own) assert.ok(granted.includes(`core:window:allow-${right}`), right);
  const main = JSON.parse(read("../../src-tauri/capabilities/default.json"));
  assert.deepEqual(main.webviews, ["main"]);
});
