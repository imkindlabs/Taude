// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { connectedSegments } from "../src/features/chat/lib/connected-context.ts";
import { holdsOwnOutput } from "../src/components/assistant-ui/tool-fold-exemptions.ts";
import { registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
const calls = await import("../src/features/github/call-label.ts");
const { translate } = await import("../src/i18n/messages.ts");
const { asksToConnect } = await import("../src/features/github/tool-call.ts");
const say: Parameters<typeof calls.githubCallLabel>[1] = (key, values) => translate(key, values, "en");
const githubCallLabel = (args: Record<string, unknown>) => calls.githubCallLabel(args, say);
const githubCallDetails = (args: Record<string, unknown>) => calls.githubCallDetails(args, say);

test("a GitHub call says what it does and to what", () => {
  assert.equal(githubCallLabel({ action: "push", repository: "ada/shop", branch: "main" }), "Push main to ada/shop");
  assert.equal(
    githubCallLabel({ action: "merge_pull_request", repository: "ada/shop", number: 7 }),
    "Merge pull request #7 · ada/shop",
  );
  assert.equal(githubCallLabel({ action: "delete_everything" }), "GitHub");
  assert.equal(githubCallLabel({ action: "" }), "GitHub");
});

test("a public repository is called public, and only when it will be", () => {
  const made = { action: "create_repository", repository: "shop" };
  assert.match(githubCallLabel({ ...made, private: false }), /public/);
  assert.deepEqual(githubCallDetails({ ...made, private: false }), [{ label: "Who can see it", value: "Everyone" }]);
  for (const value of [true, undefined, "false", 0]) assert.match(githubCallLabel({ ...made, private: value }), /private/);
});

test("nothing in a GitHub call is approved unseen", () => {
  const shown = githubCallDetails({ action: "commit", text: "Fix totals", paths: ["cart.py", "test_cart.py"] });
  assert.deepEqual(shown, [
    { label: "Message", value: "Fix totals" },
    { label: "Files", value: "cart.py\ntest_cart.py" },
  ]);
  const pull = githubCallDetails({ action: "open_pull_request", title: "Totals", text: "Why", branch: "fix", base: "main" });
  assert.deepEqual(pull.map(({ value }) => value), ["Totals", "Why", "fix", "main"]);
});

test("arguments of the wrong type are ignored, not drawn or thrown on", () => {
  for (const wrong of [null, 7, {}, ["x"], true]) {
    const call = { action: "push", repository: wrong, branch: wrong, title: wrong, text: wrong, paths: wrong, base: wrong };
    assert.equal(githubCallLabel(call), "Push this branch to GitHub");
    assert.ok(githubCallDetails(call).every(({ value }) => typeof value === "string"));
    assert.equal(githubCallLabel({ action: wrong }), "GitHub");
    assert.equal(asksToConnect({ action: wrong }), false);
  }
});

test("before an account is connected, a call only asks to connect one", () => {
  assert.equal(asksToConnect({}), true);
  assert.equal(githubCallLabel({}), "Connect GitHub");
  // Its button is never folded away; the steps that do something are.
  const call = { type: "tool-call", toolName: "github", result: "ok" };
  assert.equal(holdsOwnOutput({ ...call, args: {} }), true);
  assert.equal(holdsOwnOutput({ ...call, args: { action: "push" } }), false);
});

test("the parts of a prompt always add up to what the server reported", () => {
  const parts = { system: 80, memory: 20, tools: 400, mcp: 0 };
  for (const used of [42_100, 500, 300, 0]) {
    const found = connectedSegments(parts, used);
    assert.equal(found.reduce((sum, { tokens }) => sum + tokens, 0), used);
    assert.ok(found.every(({ tokens }) => tokens >= 0));
  }
  assert.deepEqual(connectedSegments(parts, 1000), [
    { key: "system", tokens: 80 },
    { key: "tools", tokens: 400 },
    { key: "memory", tokens: 20 },
    { key: "messages", tokens: 500 },
  ]);
});
