// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { stepsBeforeAnswer } from "../src/components/assistant-ui/steps-before-answer.ts";
import {
  DEFAULT_THINKING_VISIBILITY,
  DEFAULT_TOOL_VISIBILITY,
  VIEW_LEVELS,
  VIEW_LEVEL_NAMES,
  viewLevelOf,
} from "../src/features/chat/utils/display-visibility.ts";

test("a new Taude shows the normal view, and each view is recognised again", () => {
  assert.equal(
    viewLevelOf({
      thinkingVisibility: DEFAULT_THINKING_VISIBILITY,
      toolVisibility: DEFAULT_TOOL_VISIBILITY,
      foldToolActivityIntoThinking: false,
    }),
    "normal",
  );
  for (const name of VIEW_LEVEL_NAMES) assert.equal(viewLevelOf(VIEW_LEVELS[name]), name);
});

test("a mix of one's own is no view, but a fold that cannot show does not count", () => {
  assert.equal(viewLevelOf({ thinkingVisibility: "auto", toolVisibility: "auto", foldToolActivityIntoThinking: false }), null);
  // Always open tool calls keep their own rows, whatever the fold says.
  assert.equal(viewLevelOf({ ...VIEW_LEVELS.everything, foldToolActivityIntoThinking: true }), "everything");
});

test("Focus folds the work before the last thing said, and only when there is some", () => {
  const text = (value: string) => ({ type: "text", text: value });
  const tool = (result = "ok") => ({ type: "tool-call", toolName: "terminal", args: { command: "ls" }, result });
  const thought = { type: "reasoning", text: "hm" };
  let id = 0;
  const steps = (...content: { type: string; text?: unknown }[]) => {
    const found = stepsBeforeAnswer({ id: `m${id++}`, content });
    return found && { steps: found.steps.length, failed: found.steps.filter((step) => step.state === "failed").length, answerAt: found.answerAt };
  };
  assert.deepEqual(steps(thought, text("I look."), tool(), thought, tool(), text("Done.")), { steps: 2, failed: 0, answerAt: 5 });
  // What comes after the answer is not hidden, nor counted.
  assert.deepEqual(steps(tool(), text("Done."), tool()), { steps: 1, failed: 0, answerAt: 1 });
  assert.deepEqual(steps(tool(), text("Done."), text("  ")), { steps: 1, failed: 0, answerAt: 1 });
  // A step that went wrong is told on the line, whatever the answer says.
  assert.deepEqual(steps(tool("Exit code 1:\nFAIL"), tool(), text("All tests pass.")), { steps: 2, failed: 1, answerAt: 2 });
  assert.equal(steps(thought, text("Hello.")), null, "one thought is one line already");
  assert.equal(steps(tool(), tool()), null, "nothing said: the work is all there is");
  assert.equal(steps(), null);
});
