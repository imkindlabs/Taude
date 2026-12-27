// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { elsewhere } from "../src/features/chat/utils/elsewhere-runs.ts";
import { readSrc } from "./helpers/kit.ts";

test("a run counts as elsewhere only while this window neither follows it nor just did", () => {
  const runs = { phone: "approval", here: "working", ended: "working" } as const;
  // "ended" ran here when the server was asked: its answer is older than what the window knows.
  assert.deepEqual(elsewhere(runs, { here: true, ended: true }, { here: true, ended: false }), { phone: "approval" });
  assert.deepEqual(elsewhere(runs, {}, { here: true }), { phone: "approval", ended: "working" });
  assert.deepEqual(elsewhere({}, { here: true }, {}), {});
});

test("the sidebar shows runs from elsewhere, but marks unread only what ran in this window", () => {
  const sidebar = readSrc("components/app-sidebar.tsx");
  assert.match(sidebar, /const runningByThreadId = useWorkingThreads\(\);/);
  assert.match(sidebar, /const approvalWaitingThreadIds = useAskingThreads\(\);/);
  assert.match(sidebar, /wasRunning &&\s*!runningHere\[threadId\] &&/);
  assert.match(sidebar, /previousRunningByThreadIdRef\.current = runningHere;/);
});
