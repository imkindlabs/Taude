// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// Batches are serial, so stalls add up; this pins the budget.

import assert from "node:assert/strict";
import test from "node:test";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const CHECK = fileURLToPath(
  new URL(
    "../src/features/model-picker/components/model-selector/model-catalog.check.ts",
    import.meta.url,
  ),
);

test("the whole network pass is bounded, not just each request", () => {
  const source = readFileSync(CHECK, "utf8");
  assert.match(
    source,
    /Date\.now\(\) >= networkDeadlineAt/,
    "fetchWithRetry must short-circuit once the overall budget is spent",
  );
  assert.match(
    source,
    /networkDeadlineAt = Date\.now\(\) \+ NETWORK_DEADLINE_MS/,
    "the deadline has to be armed when the network pass starts",
  );
});
