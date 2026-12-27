// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";

test("Settings > Browser > Browser use links to its docs page in a new tab", () => {
  const settings = readSrc("features/settings/tabs/browser-agent-settings.tsx");
  assert.match(settings, /BROWSER_USE_DOCS_URL = "https:\/\/unsloth\.ai\/docs\/basics\/browser-use"/);
  const tab = readSrc("features/settings/tabs/browser-tab.tsx");
  assert.match(tab, /href=\{BROWSER_USE_DOCS_URL\}\s+target="_blank"\s+rel="noopener noreferrer"/);
});

test("the browser suggests neutral sites, and each can be hidden", () => {
  const page = readSrc("features/browser/new-tab-page.tsx");
  assert.doesNotMatch(page, /url: "https:\/\/(docs\.)?unsloth\.ai/);
  assert.match(page, /url: "https:\/\/huggingface\.co"/);
  assert.doesNotMatch(page, /hosts\.has\(hostOf\(/);
  assert.match(page, /hideSuggestion\(siteKey\(site\.url\)\)/);
});

test("of the local addresses a link opens only a website that is being built here", () => {
  const index = readSrc("features/browser/index.ts");
  const body = index.slice(index.indexOf("export function openUrlInBrowser("), index.indexOf("export function openUrlInBrowserPanel("));
  assert.match(body, /if \(isLoopbackUrl\(url\)\) \{\s+if \(!useNativeBrowser\.getState\(\)\.enabled\) return false;\s+void openLocalLink\(url\);\s+return true;\s+\}\s+if \(!useBrowserPrefsStore\.getState\(\)\.openLinksInBrowser\) return false;\s+useBrowserStore\.getState\(\)\.openUrl\(url\);/);
});
