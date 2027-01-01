// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { latestTaskList, messageGoal, messageTaskList, parseTaskList, stepsInView, taskListMarkdown, taskProgress, updatesTaskList } from "../src/features/chat/lib/task-list.ts";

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
  assert.deepEqual(stepsInView(list(3, 12)), { from: 0, to: 12 });
  assert.deepEqual(stepsInView(list(0, 20)), { from: 0, to: 10 });
  assert.deepEqual(stepsInView(list(2, 20)), { from: 0, to: 11 });
  assert.deepEqual(stepsInView(list(6, 20)), { from: 5, to: 15 });
  assert.deepEqual(stepsInView(list(20, 20)), { from: 10, to: 20 });
  assert.deepEqual(stepsInView(list(3, 13)), { from: 2, to: 13 });
});

const call = (args: unknown, result?: unknown) => ({ type: "tool-call", toolName: "update_todos", args, result });
const told = (marks: string) =>
  ["Task list updated: some done.", ...[...marks].map((mark, at) => `${at + 1}. [${mark}] Step ${at + 1}`)].join("\n");
const states = (items: { status: string }[] | null) => items?.map((item) => item.status);

test("a call that only says next shows the list its result tells of, and changes nothing until then", () => {
  const begun = call({ goal: "I'm building it.", todos: [{ step: "Step 1" }, { step: "Step 2" }] }, told("> "));
  const reply = (...rest: unknown[]) => ({ content: [begun, ...rest] });
  assert.deepEqual(states(messageTaskList(reply())), ["in_progress", "pending"]);
  assert.deepEqual(states(messageTaskList(reply(call({ next: true })))), ["in_progress", "pending"]);
  assert.deepEqual(states(messageTaskList(reply(call({ next: true }, { text: told("x>") })))), ["completed", "in_progress"]);
  assert.equal(messageGoal(reply(call({ next: true }, told("x>")))), "I'm building it.");
  assert.equal(messageGoal({ content: [call({ goal: " " })] }), null);
});

test("steps need no status: the first one starts, and one still being written waits for the next", () => {
  const todos = [{ step: "Read" }, "Write", { step: "Che" }];
  assert.deepEqual(parseTaskList({ todos }, true), [step("Read", "in_progress"), step("Write", "pending")]);
  assert.deepEqual(states(parseTaskList({ todos })), ["in_progress", "pending", "pending"]);
});

test("the last step is done when the answer ends whole, not when it was stopped or steps are left", () => {
  const ended = (marks: string, type = "complete", text = "All set.") =>
    states(messageTaskList({ content: [call({ next: true }, told(marks)), { type: "text", text }], status: { type } }));
  assert.deepEqual(ended("xx>"), ["completed", "completed", "completed"]);
  for (const list of [ended("xx>", "incomplete"), ended("xx>", "running"), ended("xx>", "complete", " ")]) assert.equal(list?.at(-1), "in_progress");
  assert.deepEqual(ended("x> "), ["completed", "in_progress", "pending"]);
});

test("only the reply that sent the list is working on it", () => {
  assert.deepEqual([message([[step("a")]]), message(), undefined].map(updatesTaskList), [true, false, false]);
});

test("progress names the step in progress, and the list saves as Markdown", () => {
  const items = parseTaskList({ todos: [step("a"), step("b\nc", "in_progress"), step("d", "pending")] }) ?? [];
  assert.deepEqual(taskProgress(items), { done: 1, total: 3, current: items[1], finished: false });
  assert.equal(taskListMarkdown(items, "Plan"), "# Plan\n\n- [x] a\n- [ ] b c\n- [ ] d\n");
});
