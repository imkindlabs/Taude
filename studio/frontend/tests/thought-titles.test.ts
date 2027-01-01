// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { ALONE, BLANK, joinSteps, rangesFrom } from "../src/components/assistant-ui/answer-parts-window.ts";
import { chatToolActivity, describeActivity, describeRun } from "../src/features/chat/lib/activity.ts";
import { separateTitles } from "../src/lib/thought-titles.ts";

test("titles that arrive glued together get a line each, and the same one is said once", () => {
  assert.equal(separateTitles("**Selecting online mode****Selecting online mode**"), "**Selecting online mode**");
  assert.equal(separateTitles("**Reading the file****Fixing the bug**"), "**Reading the file**\n\n**Fixing the bug**");
  assert.equal(
    separateTitles("**Reading**\n\nIt starts here.\n\n**Reading**\n\nIt goes on."),
    "**Reading**\n\nIt starts here.\n\n**Reading**\n\nIt goes on.",
  );
  for (const plain of ["", "I look.", "The password is a****b", "**One** and **two**", "**Still wri", "**One**", "2****3 is not it"])
    assert.equal(separateTitles(plain), plain);
});

const drawn = (kinds: string[], live = false) =>
  joinSteps(rangesFrom(kinds, 0), kinds, live).map((range) =>
    range.type === "single" ? `${kinds[range.index]}` : `${range.type} ${range.startIndex}-${range.endIndex}`,
  );
const [R, T] = ["reasoning", "tool-call"];

test("a job of many steps is one line, with its thoughts inside", () => {
  assert.deepEqual(drawn([R, T, R, T, T, R, T, "text"]), ["steps 0-6", "text"]);
  assert.deepEqual(drawn([T, R, "text", R, T, "text"]), ["steps 0-1", "text", "steps 3-4", "text"]);
  // Text with nothing in it is no reason to begin a new line.
  assert.deepEqual(drawn([R, T, BLANK, R, T, BLANK, "text"]), ["steps 0-4", BLANK, "text"]);
});

test("the thought the model is at is not hidden in the line, and joins it with the next step", () => {
  assert.deepEqual(drawn([R], true), ["thoughts 0-0"]);
  assert.deepEqual(drawn([R, T, R], true), ["steps 0-1", "thoughts 2-2"]);
  assert.deepEqual(drawn([R, T, R, T], true), ["steps 0-3"]);
  assert.deepEqual(drawn([R, T, R], false), ["steps 0-2"]);
});

test("thoughts alone, steps alone and a call that has to stay in sight are as they were", () => {
  assert.deepEqual(drawn([R, "text"]), ["thoughts 0-0", "text"]);
  assert.deepEqual(drawn([T, T, "text"]), ["tools 0-1", "text"]);
  assert.deepEqual(drawn([BLANK, R, BLANK]), [BLANK, "thoughts 1-1", BLANK]);
  assert.deepEqual(drawn([R, T, R, ALONE, R, T]), ["steps 0-2", ALONE, "steps 4-5"]);
  assert.deepEqual(drawn([]), []);
});

test("a step that never ran is not counted as done", () => {
  const tr = (key: string, values?: Record<string, unknown>) => `${key} ${values?.count ?? ""}`.trim();
  const call = (at: number, result?: string) => ({ type: "tool-call", toolCallId: `c${at}`, toolName: "python", args: { code: "1" }, result });
  const said = (...results: (string | undefined)[]) =>
    describeRun(chatToolActivity([{ id: `m${results.join()}`, content: results.map((result, at) => call(at, result)) }]), tr).text;
  assert.equal(said("1", "2", undefined), "python.group 2");
  assert.equal(said("1", undefined), "python.done");
  assert.equal(said("1", "Unsloth did not execute this tool call because the tool is disabled."), "python.done");
  assert.equal(said("1", "Taude did not run this call because an identical one had already completed."), "python.done");
  assert.equal(said(undefined, undefined), "python.group 2 · stopped");
  assert.equal(said(undefined), "python.done · stopped");
});

test("a script handed over as text is called by what it is, not by how it gets there", () => {
  const say = (command: string) => {
    const [step] = chatToolActivity([
      { id: "m", content: [{ type: "tool-call", toolCallId: "a", toolName: "terminal", args: { command }, result: "ok" }] },
    ]);
    return describeActivity(step, (key, values) => `${key} ${(values as { subject?: string })?.subject ?? ""}`.trim());
  };
  for (const command of ["python3 - <<'PY'\nprint(1)\nPY", "python <<EOF\nprint(1)\nEOF", "/usr/bin/python3.12 -u - <<\"PY\"\n1\nPY"])
    assert.equal(say(command), "python.done");
  assert.equal(say("cat > notes.md <<'EOF'\nhello\nEOF"), "terminal.done cat > notes.md");
  assert.equal(say("python build.py"), "terminal.done python build.py");
  assert.equal(say("echo a << 2"), "terminal.done echo a << 2");
  assert.equal(say("cat <<< hello"), "terminal.done cat <<< hello");
});
