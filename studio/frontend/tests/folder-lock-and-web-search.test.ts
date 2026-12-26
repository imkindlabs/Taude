// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { OWNER_ONLY_SETTINGS_TABS } from "../src/features/settings/settings-tab-visibility.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";
import { readSrc } from "./helpers/kit.ts";

type Reply = { ok: boolean; body: unknown };

function folderLock(reply: () => Reply) {
  const sent: [string, string | undefined, string | undefined][] = [];
  let state: Record<string, unknown> = {};
  const store = Object.assign((pick: (s: unknown) => unknown) => pick(state), {
    getState: () => state,
    setState: (next: object) => {
      state = { ...state, ...next };
    },
  });
  const lock = loadWithStubs<{
    useFolderLock: () => boolean;
    setFolderLock: (on: boolean) => Promise<void>;
  }>(new URL("../src/features/auth/folder-lock.ts", import.meta.url), {
    react: { useEffect: (effect: () => void) => effect() },
    zustand: {
      create: (initial: () => Record<string, unknown>) => {
        state = initial();
        return store;
      },
    },
    "@/lib/format-fastapi-error": { readFastApiError: async () => "refused" },
    "./api": {
      authFetch: async (url: string, init?: RequestInit) => {
        sent.push([url, init?.method, init?.body as string | undefined]);
        const { ok, body } = reply();
        return { ok, json: async () => body };
      },
    },
  });
  return { lock, sent };
}

const settled = () => new Promise((resolve) => setTimeout(resolve, 5));

test("the folder lock shows as on until the server says it is off", async () => {
  const { lock, sent } = folderLock(() => ({ ok: true, body: { on: false, locked_by_environment: false } }));
  assert.equal(lock.useFolderLock(), true);
  await settled();
  assert.equal(lock.useFolderLock(), false);
  await settled();
  assert.equal(sent.length, 1, "asked once for the whole app");
});

test("a failed read or a refused change leaves the lock showing on", async () => {
  const { lock } = folderLock(() => ({ ok: false, body: null }));
  lock.useFolderLock();
  await settled();
  assert.equal(lock.useFolderLock(), true);
  await assert.rejects(lock.setFolderLock(false), /refused/);
  assert.equal(lock.useFolderLock(), true);
});

test("turning the lock off is confirmed first, and turning it on is not", () => {
  const tab = readSrc("features/settings/tabs/sandbox-tab.tsx");
  assert.match(tab, /onCheckedChange=\{\(next\) => \(next \? save\(true\) : setConfirmOff\(true\)\)\}/);
  assert.match(tab, /\{isOwner \? <FolderLockSection \/> : null\}/);
});

test("the web search page is the owner's and never shows a saved key", () => {
  assert.ok(OWNER_ONLY_SETTINGS_TABS.has("web-search"));
  const tab = readSrc("features/settings/tabs/web-search-tab.tsx");
  assert.match(tab, /type=\{own \? "text" : "password"\}/);
  assert.doesNotMatch(readSrc("features/settings/api/web-search.ts"), /api_key|savedKey/);
});
