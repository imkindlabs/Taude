// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { SLASH_COMMANDS, isSlashCommand, matchingCommands } from "../src/components/assistant-ui/slash-commands.ts";

test("typing after the slash narrows the list by how a command begins", () => {
  assert.deepEqual(matchingCommands(""), [...SLASH_COMMANDS]);
  assert.deepEqual(matchingCommands("Co"), ["compact", "context"]);
  assert.deepEqual(matchingCommands("text"), []);
});

test("only a whole command alone in the box is one", () => {
  for (const command of SLASH_COMMANDS) assert.ok(isSlashCommand(`/${command} `), command);
  for (const text of ["/comp", "/compact now", "compact", "please /compact", "/"]) assert.ok(!isSlashCommand(text), text);
});

test("every listed command is one the message box carries out", () => {
  const thread = readFileSync(new URL("../src/components/assistant-ui/thread.tsx", import.meta.url), "utf8");
  for (const command of SLASH_COMMANDS) {
    const name = `is${command[0].toUpperCase()}${command.slice(1)}Command(composerText)`;
    assert.ok(thread.includes(name), name);
  }
});
