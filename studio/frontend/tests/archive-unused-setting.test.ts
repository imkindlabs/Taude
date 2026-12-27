// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import { installLocalStorageFake, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
const { store } = installLocalStorageFake();
const { ARCHIVE_UNUSED_DAYS, useChatPreferencesStore } = await import(
  "../src/features/chat/stores/chat-preferences-store.ts"
);

test("unused chats are left alone until the user says how long is unused", () => {
  assert.equal(useChatPreferencesStore.getState().archiveUnusedDays, 0);
});

test("a saved number that is not on offer counts as never", async () => {
  const from = async (archiveUnusedDays: unknown) => {
    store.set("unsloth_chat_preferences", JSON.stringify({ state: { archiveUnusedDays }, version: 1 }));
    await useChatPreferencesStore.persist.rehydrate();
    return useChatPreferencesStore.getState().archiveUnusedDays;
  };
  assert.equal(await from(30), 30);
  for (const odd of [1, -7, "30", null, undefined]) assert.equal(await from(odd), 0, String(odd));
});

test("the server keeps every choice, or it would be gone on the next start", async () => {
  const model = await readFile(new URL("../../backend/routes/settings.py", import.meta.url), "utf8");
  assert.ok(model.includes(`archiveUnusedDays: Optional[Literal[${ARCHIVE_UNUSED_DAYS.join(", ")}]] = None`));
});
