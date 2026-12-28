// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";

const ID = "0011223344556677";

class Store {
  kept = new Map<string, string>();
  get length() { return this.kept.size; }
  key(index: number) { return [...this.kept.keys()][index] ?? null; }
  getItem(name: string) { return this.kept.get(name) ?? null; }
  setItem(name: string, value: string) { this.kept.set(name, String(value)); }
  removeItem(name: string) { this.kept.delete(name); }
  clear() { this.kept.clear(); }
}

// Before anything is imported: the choice is read once, when the window loads.
const local = new Store();
local.setItem("bleep.computer", JSON.stringify({ id: ID, name: "Study" }));
local.setItem("chat-draft:latest", "mine");
(globalThis as Record<string, unknown>).window = {
  localStorage: local, sessionStorage: new Store(), Storage: Store, addEventListener() {},
  location: { pathname: "/chat", href: "http://127.0.0.1:1/chat", protocol: "http:" },
};
const { apiUrl, backendPathUrl, isTauriHere, protectedBackendMediaPath } = await import("../src/lib/api-base.ts");

test("requests go through this computer to the other one, except about who may come in", () => {
  assert.equal(apiUrl("/api/chat/threads"), `/far/${ID}/api/chat/threads`);
  assert.equal(apiUrl("/api/authors"), `/far/${ID}/api/authors`);
  assert.equal(backendPathUrl("/v1/files/1"), `/far/${ID}/v1/files/1`);
  assert.ok(protectedBackendMediaPath(apiUrl("/api/images/gallery/a.png/file")));
  for (const home of ["/api/auth/refresh", "/api/computers", "/api/computers/near", "/api/linked-devices?x=1", "/chat", "https://x.example/api/y"])
    assert.equal(apiUrl(home), home);
  assert.equal(isTauriHere, false);
});

test("a draft from this computer is not shown there", () => {
  assert.equal(local.getItem("chat-draft:latest"), null);
});
