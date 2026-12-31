// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { latestTaskList, messageTaskList, parseTaskList, stepsInView, taskListMarkdown, taskProgress, updatesTaskList } from "../src/features/chat/lib/task-list.ts";

const message = (...calls: [unknown, string?][]) => ({
  content: calls.map(([todos, result]) => ({ type: "tool-call", toolName: "update_todos", args: { todos }, result })),
});
const step = (name: string, status = "completed") => ({ step: name, status });

test("the chat shows the latest accepted list, and only the finished steps of a streaming one", () => {
  const latest = [step("Plan"), step("Build")];
  const rejected: [unknown, string] = [[step("x", "doing")], "Error: status must be one of pending"];
  assert.deepEqual(latestTaskList([message([[step("Plan")], "ok"]), message([latest, "ok"], rejected)]), latest);
  const live = message([[step("Read", "in_progress"), { step: "Wri" }]]);
  assert.deepEqual(latestTaskList([live], live), [step("Read", "in_progress")]);
});

test("a list being sent again never makes the one on screen shorter", () => {
  const known = [step("Plan", "in_progress"), step("Build", "pending")];
  assert.deepEqual(messageTaskList(message([known, "ok"], [[step("Plan")]])), known);
  assert.deepEqual(messageTaskList(message([known, "ok"], [[step("Plan"), step("Build")]])), [step("Plan"), step("Build")]);
});

test("a long list shows the step at work with what is next to it, never a line for a single one", () => {
  const list = (done: number, all: number) => Array.from({ length: all }, (_, at) => step(`${at}`, at < done ? "completed" : "pending"));
  assert.deepEqual(stepsInView(list(3, 8)), { from: 0, to: 8 });
  assert.deepEqual(stepsInView(list(0, 20)), { from: 0, to: 6 });
  assert.deepEqual(stepsInView(list(2, 20)), { from: 0, to: 7 });
  assert.deepEqual(stepsInView(list(10, 20)), { from: 9, to: 15 });
  assert.deepEqual(stepsInView(list(20, 20)), { from: 14, to: 20 });
  assert.deepEqual(stepsInView(list(3, 9)), { from: 2, to: 9 });
});

test("only the reply that sent the list is working on it", () => {
  assert.deepEqual([message([[step("a")]]), message(), undefined].map(updatesTaskList), [true, false, false]);
});

test("progress names the step in progress, and the list saves as Markdown", () => {
  const items = parseTaskList({ todos: [step("a"), step("b\nc", "in_progress"), step("d", "pending")] }) ?? [];
  assert.deepEqual(taskProgress(items), { done: 1, total: 3, current: items[1], finished: false });
  assert.equal(taskListMarkdown(items, "Plan"), "# Plan\n\n- [x] a\n- [ ] b c\n- [ ] d\n");
});
