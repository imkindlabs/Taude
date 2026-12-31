// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import {
  PLUS_MENU_HINT_PREFIX,
  type PlusMenuHintGate,
  type PlusMenuHintState,
  createPlusMenuHintLifecycle,
  plusMenuHintVisible,
  readPlusMenuHint,
  readPlusMenuHintFrom,
} from "../src/features/chat/plus-menu-hint-state.ts";
import { ACCOUNT_KEYED_PREFIXES } from "../src/lib/account-transition.ts";
import { enText } from "./helpers/en-text.ts";
import { readSrcAsync } from "./helpers/kit.ts";

const ready: PlusMenuHintGate = {
  state: "pending",
  modelReady: true,
  pickerOpen: false,
  plusOpen: false,
  onboarding: false,
  chatActive: true,
  messageCount: 0,
};

test("shows once a model is picked and the picker has closed", () => {
  assert.equal(plusMenuHintVisible(ready), true);
});

test("never stacks on the picker, the + menu or onboarding", () => {
  assert.equal(plusMenuHintVisible({ ...ready, pickerOpen: true }), false);
  assert.equal(plusMenuHintVisible({ ...ready, plusOpen: true }), false);
  assert.equal(plusMenuHintVisible({ ...ready, onboarding: true }), false);
});

test("waits for a usable model and an empty chat", () => {
  assert.equal(plusMenuHintVisible({ ...ready, modelReady: false }), false);
  assert.equal(plusMenuHintVisible({ ...ready, messageCount: 1 }), false);
  assert.equal(plusMenuHintVisible({ ...ready, chatActive: false }), false);
});

test("only an armed, unfinished hint shows", () => {
  assert.equal(plusMenuHintVisible({ ...ready, state: null }), false);
  assert.equal(plusMenuHintVisible({ ...ready, state: "done" }), false);
});

test("unreadable storage reads as done, never as a hint that cannot be dismissed", () => {
  const broken = {
    getItem: () => {
      throw new Error("blocked");
    },
  };
  assert.equal(readPlusMenuHint(broken, "k"), "done");
  assert.equal(readPlusMenuHint({ getItem: () => "junk" }, "k"), null);
});

test("the hint state is kept per account across sign-ins", () => {
  assert.ok(
    (ACCOUNT_KEYED_PREFIXES as readonly string[]).includes(
      PLUS_MENU_HINT_PREFIX,
    ),
  );
});

test("the welcome arms it, and each answer goes where it says", async () => {
  const welcome = await readSrcAsync("features/onboarding/components/welcome.tsx");
  assert.equal(welcome.match(/armPlusMenuHint\(\)/g)?.length, 1);
  assert.match(welcome, /setChatModelRequest\(\{ checkpoint: ending\.model\.id, newChat, meta: ending\.model\.meta \}\)/);
  assert.match(welcome, /if \(ending\.kind === "models"\) whenReady\(\(\) => triggerShortcut\("openModelPicker"\)\);/);
  assert.match(welcome, /openConnectionSettings\(newConnectionRequest\(ending\.type\)\)/);
});
