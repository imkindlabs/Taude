// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { onlyOwnServerModel } from "../src/features/chat/lib/own-server-types.ts";

const option = (id: string, providerType: string) => ({ id, providerType });

test("a new chat starts on the one model the user already runs", () => {
  assert.equal(onlyOwnServerModel([option("qwen", "llama_cpp")]), "qwen");
  assert.equal(onlyOwnServerModel([option("gpt", "openai"), option("qwen", "llama_cpp")]), "qwen");
});

test("a company's model, or a choice between several, is never made for the user", () => {
  assert.equal(onlyOwnServerModel([]), null);
  assert.equal(onlyOwnServerModel([option("gpt", "openai")]), null);
  assert.equal(onlyOwnServerModel([option("a", "ollama"), option("b", "ollama")]), null);
});
