// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { en } from "../src/i18n/locales/en.ts";
import { LEVELS, seenText, timeLeft } from "../src/features/linked-devices/words.ts";

test("a device's last visit reads like a sentence", () => {
  const now = 1_800_000_000_000;
  const t = (key: string, values: Record<string, unknown> = {}) =>
    (key.split(".").reduce<unknown>((tree, part) => (tree as Record<string, unknown>)[part], en) as string).replace(
      /\{(\w+)\}/g,
      (_, name: string) => String(values[name]),
    );
  const seen = (minutes: number, lastRoute: "wifi" | "away" = "wifi") =>
    seenText({ lastSeenAt: now - minutes * 60_000, lastRoute }, now, t, "en");
  assert.equal(seenText({ lastSeenAt: null, lastRoute: null }, now, t, "en"), "Never connected");
  assert.equal(seen(0), "Connected, on this Wi-Fi");
  assert.equal(seen(-3), "Connected, on this Wi-Fi");
  assert.equal(seen(5, "away"), "5 min. ago, remotely");
  assert.equal(seen(60), "1 hr. ago, on this Wi-Fi");
  assert.equal(seen(60 * 49), "2 days ago, on this Wi-Fi");
});

test("a code's time runs down to zero and stops there", () => {
  assert.equal(timeLeft(300), "5:00");
  assert.equal(timeLeft(59.2), "1:00");
  assert.equal(timeLeft(9), "0:09");
  assert.equal(timeLeft(-4), "0:00");
});

test("the levels go from least to most", () => {
  assert.deepEqual(
    LEVELS.map((level) => level.id),
    ["watch", "chat", "full"],
  );
});
