// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { splitStyle, withStyle } from "../src/features/images/lib/image-styles.ts";
import { WORDLESS_PROMPTS, typedPrompt } from "../src/features/images/lib/wordless.ts";

test("words the app sent for an empty box are not shown as typed", () => {
  for (const words of Object.values(WORDLESS_PROMPTS)) {
    assert.equal(typedPrompt(words), "");
    assert.equal(typedPrompt(splitStyle(withStyle(words, null)).text), "");
  }
  assert.equal(typedPrompt("a small red boat"), "a small red boat");
});
