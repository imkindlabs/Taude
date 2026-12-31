// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { memoryChanges } from "../src/components/assistant-ui/memory-changes.ts";

const call = (value: string | null, result = "Memory updated: personal.pet. The chat shows this by itself.", scope = "personal") => ({
  type: "tool-call",
  toolName: "update_memory",
  args: { scope, key: "pet", value },
  result,
});

test("the note under an answer names what was really saved", () => {
  assert.deepEqual(memoryChanges([{ type: "text" }, call("You have a dog named Pixel.")]), {
    saved: ["You have a dog named Pixel."],
    forgotten: false,
    project: false,
  });
  assert.deepEqual(memoryChanges([call(null, undefined, "project")]), { saved: [], forgotten: true, project: true });
});

test("a failed or repeated save, and other tools, leave no note", () => {
  assert.equal(memoryChanges([call("x", "Error: Memory is full.")]), null);
  assert.equal(memoryChanges([call("x", "Memory unchanged: personal.pet.")]), null);
  assert.equal(memoryChanges([{ ...call("x"), toolName: "terminal" }]), null);
});
