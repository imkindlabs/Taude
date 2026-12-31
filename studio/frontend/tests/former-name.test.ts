// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { carryOver, forgetOldSwitch } from "../src/lib/former-name.ts";

class Kept extends Map<string, string> {
  getItem = (key: string) => this.get(key) ?? null;
  setItem = (key: string, value: string) => {
    this.set(key, value);
    Object.assign(this, { [key]: value });
  };
  removeItem = (key: string) => {
    this.delete(key);
    delete (this as Record<string, unknown>)[key];
  };
}

test("what was kept under the former name goes on under the new one", () => {
  const kept = new Kept();
  const before = {
    bleep_optional_features: "a",
    "bleep.computer": "b",
    "bleep:places-last": "c",
    "far:9f2c:bleep_workspace_mode": "d",
    bleep_news_seen: "old",
    taude_news_seen: "new",
    unsloth_locale: "de",
    bleeper: "x",
  };
  for (const [key, value] of Object.entries(before)) kept.setItem(key, value);
  carryOver(kept as unknown as Storage);
  assert.deepEqual(Object.fromEntries(kept), {
    taude_optional_features: "a",
    "taude.computer": "b",
    "taude:places-last": "c",
    "far:9f2c:taude_workspace_mode": "d",
    taude_news_seen: "new",
    unsloth_locale: "de",
    bleeper: "x",
  });
});

test("the old switch for files is forgotten once, and a choice made afterwards stays", () => {
  const kept = new Kept();
  kept.setItem("unsloth_chat_code_tools_enabled", "false");
  kept.setItem("unsloth_chat_tools_enabled", "false");
  kept.setItem("unsloth_chat_pills_by_model", JSON.stringify({ qwen: { codeToolsEnabled: false, toolsEnabled: true } }));
  forgetOldSwitch(kept as unknown as Storage);
  assert.deepEqual(Object.fromEntries(kept), {
    unsloth_chat_tools_enabled: "false",
    unsloth_chat_pills_by_model: JSON.stringify({ qwen: { toolsEnabled: true } }),
    taude_chat_makes_files: "1",
  });
  kept.setItem("unsloth_chat_code_tools_enabled", "false");
  forgetOldSwitch(kept as unknown as Storage);
  assert.equal(kept.get("unsloth_chat_code_tools_enabled"), "false");
});
