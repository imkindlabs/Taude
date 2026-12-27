// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
const {
  getExternalReasoningCapabilities,
  getProviderCapabilities,
  providerHostsCodeExecution,
  providerSupportsBuiltinCodeExecution,
} = await import("../src/features/chat/provider-capabilities.ts");

const reasoning = (model: string) => getExternalReasoningCapabilities("custom", model, { apiType: "messages" });

test("a server of one's own that speaks Anthropic's format can think or not, in three sizes", () => {
  const caps = reasoning("qwen4-35b");
  assert.equal(caps.supportsReasoning && caps.supportsReasoningOff, true);
  assert.deepEqual(caps.reasoningEffortLevels, ["none", "low", "medium", "high"]);
  assert.equal(caps.defaultEffort, "medium");
});

test("a Claude model behind it keeps Claude's own rules", () => {
  const model = "claude-opus-4-8";
  assert.deepEqual(reasoning(model), getExternalReasoningCapabilities("anthropic", model));
  assert.deepEqual(getProviderCapabilities("custom", "messages", model), getProviderCapabilities("anthropic", undefined, model));
});

test("only the settings the format has a field for are offered", () => {
  const caps = getProviderCapabilities("custom", "messages", "qwen4-35b");
  assert.deepEqual(Object.entries(caps ?? {}).filter(([, on]) => on).map(([name]) => name), ["temperature", "topP", "topK"]);
});

test("Anthropic's own code sandbox is not offered on somebody's own server", () => {
  for (const model of ["claude-opus-4-8", "qwen4-35b"]) {
    assert.equal(providerSupportsBuiltinCodeExecution("custom", model, "http://localhost:8080/v1", "messages"), false);
  }
  assert.equal(providerHostsCodeExecution("custom", "http://localhost:8080/v1", "messages"), false);
});

test("the format can be picked, and a saved connection keeps it", () => {
  assert.match(readSrc("features/chat/chat-providers-dialog.tsx"), /<SelectItem value="messages">Anthropic Messages<\/SelectItem>/);
  assert.match(readSrc("features/chat/external-providers.ts"), /apiType === "responses" \|\| apiType === "messages" \? apiType : "chat_completions"/);
});
