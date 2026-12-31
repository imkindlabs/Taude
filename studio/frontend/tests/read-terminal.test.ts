// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";

import { type Screen, lastLines } from "../src/features/terminal/last-lines.ts";
import { callInWords } from "../src/features/chat/lib/activity.ts";
import { linesAsked } from "../src/features/chat/lib/terminal-tool.ts";
import { readSrc } from "./helpers/kit.ts";

/** As xterm keeps it: a row for each line of the window, padded, and marked when it goes on from the one above. */
function screen(rows: (string | [string])[], width = 10): Screen {
  return {
    length: rows.length,
    getLine: (at) => {
      const row = rows[at];
      if (row === undefined) return undefined;
      const text = (typeof row === "string" ? row : row[0]).padEnd(width);
      return { isWrapped: typeof row !== "string", translateToString: (trim) => (trim ? text.trimEnd() : text) };
    },
  };
}

test("the end of the terminal, without the empty rest of its window", () => {
  assert.equal(lastLines(screen(["a", "b", "", "c", "", ""]), 10), "a\nb\n\nc");
  assert.equal(lastLines(screen(["a", "b", "", "c", "", ""]), 2), "\nc");
  assert.equal(lastLines(screen(["", ""]), 5), "");
});

test("a line broken by the window's width is whole again and counts once", () => {
  const rows = screen(["first", "npm run ", ["build --fa"], ["st"], "done"]);
  assert.equal(lastLines(rows, 2), "npm run   build --fast\ndone");
  assert.equal(lastLines(screen([["the start scrolled away"], "x"], 30), 5), "the start scrolled away\nx");
});

test("reading the terminal has words of its own, also while it waits to be allowed", () => {
  const said = callInWords("read_terminal", {}, undefined, "running", (key) => key);
  assert.deepEqual(said, { subject: "console.ask", wish: null, line: "console.running" });
  assert.equal(callInWords("read_terminal", {}, "Error: no terminal", "complete", (key) => key)?.line, "failed.console");
});

test("asking which terminals there are does not load the terminal", () => {
  for (const file of ["features/terminal/read.ts", "features/terminal/open-shells.ts"]) {
    assert.doesNotMatch(readSrc(file), /^import (?!type)[^;]*(?:"\.\/shells"|xterm)/m, file);
  }
});

test("the lines are counted as the server counts them", () => {
  for (const [args, count] of [[{ lines: 40 }, 40], [{ lines: "12" }, 12], [{}, 80], [null, 80], [{ lines: 9999 }, 400], [{ lines: 0 }, 1]] as const) {
    assert.equal(linesAsked(args), count);
  }
});

test("a terminal opened before the first message stays with the chat that message begins", () => {
  assert.match(readSrc("features/terminal/shells.ts"), /onChatAdopted\(\(from, to\) => \{\s*for \(const shell of shells\.values\(\)\) if \(shell\.chats\.delete\(from\)\) shell\.chats\.add\(to\);/);
});
