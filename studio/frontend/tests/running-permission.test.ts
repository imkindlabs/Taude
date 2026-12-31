// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";

test("a permission picked while an answer runs is told to that answer, and only a real pick is", () => {
  const follow = readSrc("features/chat/lib/running-permission.ts");
  assert.match(follow, /state\.chatPermissionChoiceVersion === before\.chatPermissionChoiceVersion \|\|\s*state\.permissionMode === before\.permissionMode/);
  assert.match(follow, /if \(chat\(\) !== shown\) continue;/);
  assert.match(follow, /cancel_id: cancelId, permission_mode: state\.permissionMode/);
});

test("every kind of answer is followed from before it is sent until it ends", () => {
  const adapter = readSrc("features/chat/api/chat-adapter.ts");
  const starts = adapter.indexOf("followPermission(cancelId, () => liveThreadKey(serverCancel))");
  assert.ok(starts > 0 && starts < adapter.indexOf("externalMaxTokens = externalRequestMaxTokens"));
  assert.match(adapter, /stopFollowing\?\.\(\);\n\s*releaseLiveGenerationRun\(cancelId\);/);
  // Cloud models too: the server finds the answer by this id.
  assert.match(adapter, /model: externalSelection\.modelId,[\s\S]{0,900}cancel_id: cancelId,\n\s*stream: true/);
  // After a reload the answer goes on under its run's id.
  assert.match(readSrc("features/chat/runtime-provider.tsx"), /followPermission\(runId, \(\) => threadId\)/);
});
