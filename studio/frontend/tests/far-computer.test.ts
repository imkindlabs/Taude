// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { heardAs, isShared, readChoice, scopePrefix, scopeStorage } from "../src/lib/far-computer.ts";

const ID = "0011223344556677";

/** A browser store with the browser's own shape: everything sits on the prototype. */
function storageClass() {
  return class Store {
    kept = new Map<string, string>();
    get length() { return this.kept.size; }
    key(index: number) { return [...this.kept.keys()][index] ?? null; }
    getItem(name: string) { return this.kept.get(name) ?? null; }
    setItem(name: string, value: string) { this.kept.set(name, String(value)); }
    removeItem(name: string) { this.kept.delete(name); }
    clear() { this.kept.clear(); }
  };
}

test("what is kept for another computer stays apart from this one's", () => {
  const Store = storageClass();
  const store = new Store();
  store.setItem("chat-draft:latest", "mine");
  store.setItem("theme", "dark");
  scopeStorage(Store.prototype as unknown as Storage, scopePrefix(ID));

  assert.equal(store.getItem("chat-draft:latest"), null);
  assert.equal(store.getItem("theme"), "dark");
  store.setItem("chat-draft:latest", "theirs");
  store.setItem("theme", "light");
  assert.equal(store.length, 2);
  assert.deepEqual([store.key(0), store.key(1), store.key(2)].sort(), ["chat-draft:latest", "theme", null].sort());
  assert.equal(store.kept.get("chat-draft:latest"), "mine");
  assert.equal(store.kept.get(`far:${ID}:chat-draft:latest`), "theirs");
  assert.equal(store.kept.get("theme"), "light");

  store.clear();
  assert.deepEqual([...store.kept.entries()], [["chat-draft:latest", "mine"]]);
});

test("signing in and the window's looks are the same everywhere", () => {
  const read = (path: string) => readFileSync(new URL(path, import.meta.url), "utf8");
  const auth = [...read("../src/features/auth/session.ts").matchAll(/AUTH_[A-Z_]+_KEY = "([^"]+)"/g)].map((m) => m[1]);
  assert.ok(auth.length >= 4);
  const chrome = /ACCOUNT_CHROME_KEYS = new Set\(\[([^\]]+)\]/.exec(read("../src/lib/account-transition.ts"))?.[1] ?? "";
  const chromeKeys = [...chrome.matchAll(/"([^"]+)"/g)].map((m) => m[1]);
  assert.ok(chromeKeys.length > 10);
  for (const key of [
    ...auth,
    "unsloth.browser-account.v1", "unsloth_keyboard_shortcuts", "unsloth_web_update_dismissed:1.2",
  ])
    assert.ok(isShared(key), key);
  const apart = new Set(["unsloth-rag-preview-width", "unsloth_loaded_models_collapsed", "unsloth_loaded_models_dismissed"]);
  for (const key of chromeKeys) assert.ok(isShared(key) || apart.has(key), key);
  for (const key of ["chat-draft:latest", "unsloth_chat_external_provider_keys", "unsloth_hf_token", "unsloth_prompt_queue:1"])
    assert.ok(!isShared(key), key);
});

test("changes in other windows are heard under the right name, or not at all", () => {
  const prefix = scopePrefix(ID);
  assert.equal(heardAs(`${prefix}unsloth_pinned_models`, prefix), "unsloth_pinned_models");
  assert.equal(heardAs("unsloth_pinned_models", prefix), undefined);
  assert.equal(heardAs("theme", prefix), "theme");
  assert.equal(heardAs(null, prefix), null);
});

test("a tab keeps its own choice, a new one takes the last", () => {
  const store = (value: string | null) => ({ getItem: () => value });
  const study = JSON.stringify({ id: ID, name: "Study" });
  assert.deepEqual(readChoice(store(null), store(study)), { id: ID, name: "Study" });
  assert.equal(readChoice(store("here"), store(study)), null);
  assert.equal(readChoice(store(null), store("{broken")), null);
  assert.equal(readChoice(store(null), store(JSON.stringify({ id: "../../api", name: "x" }))), null);
});
