// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";

const kept = new Map<string, string>();
Object.defineProperty(globalThis, "localStorage", {
  configurable: true,
  value: { getItem: (key: string) => kept.get(key) ?? null, setItem: (key: string, value: string) => kept.set(key, value) },
});
const { NEWS, noteNewsSeen, useNewsStore } = await import("../src/features/news/news.ts");

test("news shows until it was seen, and what was seen before does not count for the next one", () => {
  assert.equal(useNewsStore.getState().seen, null);
  noteNewsSeen();
  assert.equal(useNewsStore.getState().seen, NEWS);
  assert.deepEqual([...kept], [["taude_news_seen", NEWS]]);
  assert.match(readSrc("features/news/news-card.tsx"), /if \(seen === NEWS\) return null;/);
});

test("somebody who starts for the first time gets no news, and a guest none that leads to the owner's settings", () => {
  const mount = readSrc("features/onboarding/onboarding-mount.tsx");
  assert.match(mount, /if \(decision\.pages\.length === ONBOARDING_PAGES\.length\) noteNewsSeen\(\);/);
  assert.match(readSrc("components/app-sidebar.tsx"), /\{isOwner && <NewsCard \/>\}/);
});
