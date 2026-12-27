// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { oneCommand } from "../src/features/terminal/command.ts";

test("a block with one command can be put in the terminal", () => {
  assert.equal(oneCommand("bash", "npm run dev\n"), "npm run dev");
  assert.equal(oneCommand("sh", "# start it\n\n$ npm run dev"), "npm run dev");
  assert.equal(oneCommand("powershell", "PS C:\\shop> git status"), "git status");
  assert.equal(oneCommand("cmd", "C:\\shop> dir /s"), "dir /s");
  assert.equal(oneCommand("PowerShell", "Get-ChildItem | Sort-Object Name"), "Get-ChildItem | Sort-Object Name");
});

test("several lines, other languages and hidden marks get no button", () => {
  assert.equal(oneCommand("bash", "cd shop\nnpm i"), null);
  assert.equal(oneCommand("python", "print(1)"), null);
  assert.equal(oneCommand(null, "npm i"), null);
  assert.equal(oneCommand("bash", "# only a remark"), null);
  assert.equal(oneCommand("bash", "echo hi\u001b[31m"), null);
  assert.equal(oneCommand("bash", "echo \u202ehsur"), null);
  assert.equal(oneCommand("bash", "echo hi\rrm -r shop"), null);
});
