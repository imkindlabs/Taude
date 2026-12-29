// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import test from "node:test";

const LOCALES = new URL("../src/i18n/locales/", import.meta.url);

test("every language has a handful of words for a model at work, none of them empty or said twice", () => {
  const files = readdirSync(LOCALES).filter((name) => name.endsWith(".ts"));
  assert.ok(files.length >= 25);
  for (const name of files) {
    const line = readFileSync(new URL(name, LOCALES), "utf8").match(/^ {4}words: "(.+)",\r?$/m);
    assert.ok(line, `${name} has no words`);
    const words = line[1].split("|");
    assert.ok(words.length >= 8, `${name} has only ${words.length}`);
    assert.equal(new Set(words).size, words.length, `${name} says one twice`);
    for (const word of words) {
      assert.equal(word, word.trim(), name);
      assert.ok(word.length > 0 && word.length <= 32, `${name}: "${word}"`);
    }
  }
});
