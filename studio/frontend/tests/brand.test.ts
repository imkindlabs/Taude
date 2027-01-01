// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { brandText } from "../vite-plugin-brand.ts";

const cases: [string, string][] = [
  ['title: "Restart Unsloth to apply."', 'title: "Restart Taude to apply."'],
  ["Unsloth's own folders", "Taude's own folders"],
  ["Unsloth’s <b>Unsloth</b>", "Taude’s <b>Taude</b>"],
  ["About Unsloth: it runs", "About Taude: it runs"],
  ['"X-Unsloth-Timezone"', '"X-Unsloth-Timezone"'],
  ['"Unsloth (this app)"', '"Taude (this app)"'],
  ["classifyUnslothSupport(Unsloth)", "classifyUnslothSupport(Taude)"],
  ["Use Unsloth optimized llama.cpp", "Use Unsloth optimized llama.cpp"],
  ["a theme copied from Unsloth, or", "a theme copied from Taude, or"],
  ["carry an Unsloth API key", "carry a Taude API key"],
  ["An Unsloth server", "A Taude server"],
  ["needs an Unsloth optimized llama.cpp update", "needs an Unsloth optimized llama.cpp update"],
  ['"Unsloth-managed folder"', '"Taude-managed folder"'],
  ['    importFromUnslothHint:\n      "Chats from Unsloth",\n    b: "Unsloth",', '    importFromUnslothHint:\n      "Chats from Unsloth",\n    b: "Taude",'],
  ["Unsloth's own quants rank first", "Unsloth's own quants rank first"],
  ["https://github.com/Unsloth/x", "https://github.com/Unsloth/x"],
  ["in the Unsloth Desktop app", "in the Taude app"],
  ['aria-label="Verified Unsloth"', 'aria-label="Verified Unsloth"'],
  ['latest: "Latest Unsloth Models",', 'latest: "Latest Unsloth Models",'],
  ['["unsloth", "Unsloth"],', '["unsloth", "Unsloth"],'],
  ["`unsloth-chats-${dateStamp()}.json`", "`taude-chats-${dateStamp()}.json`"],
  ['archived: "unsloth-archived-chats",', 'archived: "taude-archived-chats",'],
  ["`Unsloth_${stamp}_${image.seed}.png`", "`Taude_${stamp}_${image.seed}.png`"],
  ['"x-unsloth-preview-instance"', '"x-unsloth-preview-instance"'],
  ['"unsloth-download-transport-change"', '"unsloth-download-transport-change"'],
  ["// Copyright 2026-present the Unsloth AI Inc. team.", "// Copyright 2026-present the Unsloth AI Inc. team."],
];

test("only the product name changes", () => {
  for (const [from, to] of cases) assert.equal(brandText(from, "Taude"), to);
});

test("a rename never changes code around the text", () => {
  const strip = (text: string) => text.replace(/\b(a)n? (?=Unsloth|Taude)/gi, "$1 ").replace(/Unsloth(?: (?:Studio|Desktop)\b(?!-[^a-z]))?|Taude/g, "");
  const dir = path.resolve(import.meta.dirname, "../src/i18n/locales");
  for (const file of readdirSync(dir)) {
    const source = readFileSync(path.join(dir, file), "utf8");
    assert.equal(strip(brandText(source, "Taude")), strip(source), file);
  }
});
