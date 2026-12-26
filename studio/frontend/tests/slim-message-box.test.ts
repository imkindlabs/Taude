// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { readSrc } from "./helpers/kit.ts";

test("an empty message box folds onto one line unless a pill needs the second", () => {
  const thread = readSrc("components/assistant-ui/thread.tsx");
  assert.match(thread, /!hasSendableContent && composerText\.length === 0 && !isDictating && !isWritingExpanded && !overlay;/);
  assert.match(thread, /data-slim=\{slim \? "true" : undefined\}/);
  assert.match(readSrc("hooks/use-composer-pill-fit.ts"), /toggleAttribute\("data-pills", /);
  assert.match(readSrc("index.css"), /\.unsloth-composer-line\[data-slim\]:not\(\[data-pills\]\) \{/);
});
