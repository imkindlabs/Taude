// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { builtAddress, readWebsites } from "../src/features/browser/website-address.ts";

const sites = [{ port: 5173, title: "Shop" }, { port: 80, title: "" }];

test("a link to a website that is being built gets the address that works for a locked one", () => {
  assert.equal(builtAddress("http://localhost:5173/a?b=1#c", sites), "http://localhost:5173/a?b=1#c");
  assert.equal(builtAddress("http://127.0.0.1:5173", sites), "http://localhost:5173/");
  assert.equal(builtAddress("http://[::1]/x", sites), "http://localhost/x");
});

test("every other page of this computer stays out of the panel", () => {
  assert.equal(builtAddress("http://localhost:8888/", sites), null);
  assert.equal(builtAddress("https://localhost:5173/", sites), null);
  assert.equal(builtAddress("http://localhost:5173/", []), null);
});

test("an odd answer from the server is no website", () => {
  assert.deepEqual(readWebsites({ sites: [{ port: 3000, title: "A" }, { port: "x" }, { port: 0 }, null, { port: 70000 }] }), [{ port: 3000, title: "A" }]);
  assert.deepEqual(readWebsites(null), []);
  assert.deepEqual(readWebsites({ sites: "no" }), []);
});
