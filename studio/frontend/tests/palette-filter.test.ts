// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { paletteFilter } from "../src/lib/palette-filter.ts";

const AUDIO_ALIASES = ["speech", "tts", "voice", "music", "transcribe"];

test("words match in any order across the name and its aliases", () => {
  assert.ok(paletteFilter("New chat", "chat new") > 0);
  assert.ok(paletteFilter("Audio", "voice audio", AUDIO_ALIASES) > 0);
});

test("a typo of a short alias still finds the item", () => {
  assert.ok(paletteFilter("Audio", "transcrbe", AUDIO_ALIASES) > 0);
  assert.ok(paletteFilter("New chat", "nwcht") > 0);
});

test("a long keyword list is not fuzzy matched letter by letter", () => {
  const labels = Array.from(
    { length: 30 },
    (_, i) => `setting label ${i} with many words`,
  );
  assert.equal(paletteFilter("Appearance", "smw", labels), 0);
});

test("a slip of the pen is forgiven, a handful of the same letters is not a match", () => {
  const found: [string, string, string[]?][] = [
    ["setings", "SettingsCtrl+,", ["preferences"]],
    ["settng", "SettingsCtrl+,", ["preferences"]],
    ["drk", "Dark Mode", ["theme"]],
    ["imgs", "Images", ["generate"]],
    ["sidbar", "Toggle sidebarCtrl+B", ["sidebar", "collapse"]],
    ["tgl side", "Toggle sidebarCtrl+B", ["sidebar", "collapse"]],
    ["shedule", "Scheduled", ["scheduled", "schedule", "tasks"]],
    ["moniter", "Monitor", ["monitor", "gpu"]],
    ["trnaslate", "Translate", ["translate"]],
    ["настойки", "Настройки"],
  ];
  for (const [typed, name, aliases] of found) assert.ok(paletteFilter(name, typed, aliases) > 0, `${typed} finds ${name}`);

  const none: [string, string, string[]?][] = [
    ["font", "Permission:Approve for meActive", ["permission", "approve", "auto", "risky"]],
    ["font", "SkillsOff", ["skills", "agent"]],
    ["chat", "Assistants", ["assistants", "agents", "teacher", "advisor", "tutor", "coach", "templates"]],
    ["chat", "Scheduled", ["scheduled", "schedule", "tasks", "reminders"]],
    ["zz", "API & Deploy", ["api"]],
  ];
  for (const [typed, name, aliases] of none) assert.equal(paletteFilter(name, typed, aliases), 0, `${typed} is not ${name}`);

  // What was typed right comes before what was only meant.
  assert.ok(paletteFilter("Chat", "chat") > paletteFilter("Chart", "chat"));
});
