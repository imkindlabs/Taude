// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { installLocalStorageFake, readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
installLocalStorageFake();
const { lastWords } = await import("../src/features/chat/utils/last-words.ts");
const { AWAY_MS, answerToRecap, awayIn } = await import("../src/features/chat/utils/recap.ts");

test("only what came after the last tool call is the answer", () => {
  const parts = [
    { type: "reasoning", text: "first" },
    { type: "text", text: "I'll read it." },
    { type: "tool-call" },
    { type: "reasoning", text: "index 0" },
    { type: "text", text: "Fixed." },
    { type: "text", text: "Tests pass." },
  ];
  assert.deepEqual(lastWords(parts), { reply: "Fixed.\nTests pass.", thought: "index 0" });
  assert.deepEqual(lastWords(parts.slice(3)), { reply: "Fixed.\nTests pass.", thought: "index 0" });
});

test("a turn that ends with a tool call has nothing to guess from", () => {
  assert.equal(lastWords([{ type: "text", text: "Reading." }, { type: "tool-call" }]).reply, "");
  assert.equal(lastWords([]).reply, "");
});

test("keys pass through while there is no guess, and while a word is being composed", () => {
  const hook = readSrc("features/chat/hooks/use-next-message.ts");
  assert.match(hook, /if \(!text \|\| event\.isComposing\) return;/);
  assert.match(hook, /event\.shiftKey \|\| event\.ctrlKey \|\| event\.altKey \|\| event\.metaKey\) return;/);
});

const user = (id: string) => ({ id, role: "user", content: [{ type: "text" }] });
const answer = (id: string, status: string, ...types: string[]) => ({
  id,
  role: "assistant",
  status: { type: status },
  content: types.map((type) => ({ type })),
});

test("a recap is for a finished answer with some history or work behind it", () => {
  assert.equal(answerToRecap([]), null);
  assert.equal(answerToRecap([user("u"), answer("a", "complete", "text")]), null, "one glance explains it");
  assert.equal(answerToRecap([user("u"), answer("a", "complete", "tool-call", "text")]), "a");
  const longer = [user("u"), answer("a", "complete", "text"), user("v")];
  assert.equal(answerToRecap([...longer, answer("b", "complete", "text")]), "b");
  assert.equal(answerToRecap([...longer, answer("b", "running", "text")]), null);
  assert.equal(answerToRecap([...longer, answer("b", "incomplete", "text")]), null);
  assert.equal(answerToRecap(longer), null);
});

test("it is asked for once the user has shown no sign for five minutes", () => {
  assert.equal(awayIn(1_000, 1_000), AWAY_MS);
  assert.equal(awayIn(1_000, 1_000 + AWAY_MS - 5), 5);
  assert.equal(awayIn(1_000, 1_000 + 2 * AWAY_MS), 0);
});
