// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// Where a model makes its files. An OpenAI, Anthropic or Google connection used to work in that company's own
// sandbox: in Code it never saw the folder that was open, and in Chat nothing it made could be opened. The rule
// now: on this computer, inside the chat's folder, for every model that can use this computer's tools.

import assert from "node:assert/strict";
import test from "node:test";

import {
  selectCodeToolNames,
  selectedToolsRunInStudio,
} from "../src/features/chat/api/code-tool-placement.ts";
import { permissionHere } from "../src/features/chat/utils/chat-full-access.ts";
import { readSrc } from "./helpers/kit.ts";

const SOURCE = readSrc("features/chat/api/chat-adapter.ts");
const COMPOSER_SOURCE = readSrc("features/chat/shared-composer.tsx");

const turn = {
  codeToolsEnabled: true,
  codeWorkspace: false,
  supportsStudioTools: true,
  hostedCodeExecutionForThisTurn: false,
};

test("Chat makes and reads files, and only Code has a terminal", () => {
  assert.deepEqual(selectCodeToolNames(turn), { local: ["python", "edit_file", "view_image"], hosted: [] });
  assert.deepEqual(selectCodeToolNames({ ...turn, codeWorkspace: true }), {
    local: ["python", "terminal", "edit_file", "view_image"],
    hosted: [],
  });
});

test("a provider's own sandbox never takes the work away from the folder", () => {
  for (const codeWorkspace of [true, false]) {
    const both = selectCodeToolNames({ ...turn, codeWorkspace, hostedCodeExecutionForThisTurn: true });
    assert.deepEqual(both.hosted, []);
    assert.ok(both.local.includes("edit_file"));
  }
});

test("a model that cannot use this computer's tools works in its provider's sandbox, or nowhere", () => {
  const far = { ...turn, supportsStudioTools: false };
  assert.deepEqual(selectCodeToolNames(far), { local: [], hosted: [] });
  assert.deepEqual(selectCodeToolNames({ ...far, hostedCodeExecutionForThisTurn: true }), {
    local: [],
    hosted: ["code_execution"],
  });
});

test("switched off it asks for nothing on either side", () => {
  for (const supportsStudioTools of [true, false]) {
    const off = { ...turn, codeToolsEnabled: false, supportsStudioTools, hostedCodeExecutionForThisTurn: true };
    assert.deepEqual(selectCodeToolNames(off), { local: [], hosted: [] });
  }
});

test("the terminal, the task list and GitHub are asked for in Code only", () => {
  for (const tool of ["taskListTools", "terminalTool", "githubTool"]) {
    const asked = [...SOURCE.matchAll(new RegExp(`\\.\\.\\.(?:\\(options\\.pairId \\? \\[\\] : )?${tool}\\((\\w+)`, "g"))];
    assert.ok(asked.length >= 2, `${tool} moved`);
    for (const [, when] of asked) assert.equal(when, "inCode", tool);
  }
});

test("a choice made in Code counts in Chat only where the model reaches something of one's own", () => {
  const picked = (permissionMode: "ask" | "plan" | "full", chatFullAccessPreviousMode: "auto" | null = null) => ({
    permissionMode,
    bypassPermissions: permissionMode === "full",
    confirmToolCalls: permissionMode === "ask",
    deepResearchEnabled: false,
    chatFullAccessPreviousMode,
  });
  for (const mode of ["ask", "plan", "full"] as const) {
    const here = permissionHere(picked(mode), false, false);
    assert.deepEqual([here.permissionMode, here.bypassPermissions], ["auto", false], mode);
    assert.equal(permissionHere(picked(mode), true, true).permissionMode, mode);
  }
  assert.equal(permissionHere(picked("ask"), false, true).permissionMode, "ask");
  // A plan ends in a change to a project, which Chat has none of.
  assert.equal(permissionHere(picked("plan"), false, true).permissionMode, "auto");
  // Given to this very chat, on a card that asked for it.
  assert.equal(permissionHere(picked("full", "auto"), false, false).permissionMode, "full");
  assert.equal(SOURCE.match(/ withPermissionHere\((?:state|runtime), project\)/g)?.length, 2);
});

function studioToolsBranch(): string {
  const start = SOURCE.indexOf("...(ragEnabled || projectRagEnabled\n");
  assert.ok(start > 0, "the Unsloth-tools enabled_tools list moved");
  const end = SOURCE.indexOf("mcp_enabled:", start);
  assert.ok(end > start, "the Unsloth-tools branch moved");
  return SOURCE.slice(start, end);
}

test("the Unsloth branch never hardcodes local code tools", () => {
  const branch = studioToolsBranch();

  assert.doesNotMatch(
    branch,
    /codeToolsEnabled \? \["python", "terminal"\]/,
    "the Tools pill must not send local execution regardless of provider",
  );
  assert.match(branch, /\.\.\.studioLocalCodeTools/);
  assert.match(branch, /\.\.\.hostedCodeToolsForThisTurn/);
});

test("the branch is only taken when a tool Unsloth itself can run is on", () => {
  // Hosted requests must not send permission_mode; routes/inference.py 400s on it.
  const gate = SOURCE.slice(
    SOURCE.indexOf("...(supportsStudioToolsForThisTurn &&"),
    SOURCE.indexOf("enable_tools: true", SOURCE.indexOf("...(supportsStudioToolsForThisTurn &&")),
  );

  assert.ok(gate.length > 0, "the Unsloth-tools gate moved");
  assert.doesNotMatch(
    gate,
    /^\s*codeToolsEnabled \|\|$/m,
    "a bare codeToolsEnabled sends the Unsloth body for a hosted-only turn",
  );
  assert.match(gate, /studioLocalCodeTools\.length > 0/);
});

test("response details record Code from the placement, local or hosted", () => {
  const start = SOURCE.indexOf("const buildResponseDetails = (");
  const tools = SOURCE.slice(start, SOURCE.indexOf("images:", start));
  assert.match(tools, /code:\s*hostedCodeToolsForThisTurn\.length > 0 \|\|/);
  assert.match(
    tools,
    /\(supportsStudioToolsForThisTurn &&\s*studioLocalCodeTools\.length > 0\)/,
  );
});

test("the tool-calls-paused notice counts only tools Unsloth runs, not the provider's hosted ones", () => {
  const off = {
    toolsEnabled: false,
    codeToolsEnabled: false,
    mcpEnabledForChat: false,
    enabledMcpServers: 0,
    deepResearchEnabled: false,
    external: true,
    supportsStudioTools: true,
  };
  assert.equal(selectedToolsRunInStudio({ ...off, external: false, codeToolsEnabled: true }), true);
  assert.equal(selectedToolsRunInStudio({ ...off, codeToolsEnabled: true }), true);
  assert.equal(selectedToolsRunInStudio({ ...off, toolsEnabled: true }), true);
  assert.equal(
    selectedToolsRunInStudio({ ...off, toolsEnabled: true, supportsStudioTools: false }),
    false,
  );
  assert.equal(selectedToolsRunInStudio(off), false);
  assert.equal(selectedToolsRunInStudio({ ...off, mcpEnabledForChat: true }), false);
  const mcpOnly = { ...off, mcpEnabledForChat: true, enabledMcpServers: 1 };
  assert.equal(selectedToolsRunInStudio(mcpOnly), true);
  assert.equal(selectedToolsRunInStudio({ ...mcpOnly, external: false, supportsStudioTools: false }), true);
  assert.equal(selectedToolsRunInStudio({ ...mcpOnly, supportsStudioTools: false }), false);
});

test("both the single and the compare composer show the tool-calls-paused notice", () => {
  assert.match(readSrc("components/assistant-ui/thread.tsx"), /<ToolCallsPausedNotice \/>/);
  assert.match(
    COMPOSER_SOURCE,
    /<ToolCallsPausedNotice\s+checkpoints=\{\[model1\?\.id, model2\?\.id\]/,
  );
  assert.match(
    readSrc("features/chat/tool-calls-paused-notice.tsx"),
    /checkpoints\.some\(\(checkpoint\) =>\s+selectedToolsRunInStudio\(\{ \.\.\.s, enabledMcpServers, params: \{ \.\.\.s\.params, checkpoint \} \}\)/,
  );
  assert.match(readSrc("features/chat/tool-calls-paused-notice.tsx"), /useEnabledMcpServersStore\(\(s\) => s\.count\)/);
  assert.match(
    readSrc("features/chat/mcp-composer-button.tsx"),
    /if \(serversLoaded\) \{\s*useEnabledMcpServersStore\.setState\(\{\s*count: enabledCount,/,
  );
});
