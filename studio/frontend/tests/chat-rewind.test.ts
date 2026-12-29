// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// /rewind: the command match, the turn ids sent to POST /rewind, and the turn id every
// completion carries so the backend can key a turn's file checkpoints to its prompt.

import assert from "node:assert/strict";
import test from "node:test";
import { readSrc } from "./helpers/kit.ts";
import {
  collectRewindTurnIds,
  isRewindCommand,
  rewindPickerEntries,
  userMessageIdRequestField,
  userPromptPreview,
} from "../src/features/chat/utils/rewind.ts";
import { carriedNote, REWIND_NOTE, rewindNote, undoneNote } from "../src/features/chat/utils/rewind-note.ts";

test("only the bare /rewind command matches", () => {
  for (const text of ["/rewind", "  /rewind\n", "/REWIND", "/Rewind "]) {
    assert.equal(isRewindCommand(text), true, JSON.stringify(text));
  }
  for (const text of [
    "",
    "/rewind now",
    "rewind",
    "/rewinds",
    "please /rewind",
    "/ rewind",
  ]) {
    assert.equal(isRewindCommand(text), false, JSON.stringify(text));
  }
});

const branch = [
  { id: "u1", role: "user", content: [{ type: "text", text: "first" }] },
  { id: "a1", role: "assistant", content: [] },
  {
    id: "u2",
    role: "user",
    content: [{ type: "text", text: "second\n  line" }],
  },
  { id: "a2", role: "assistant", content: [] },
  { id: "u3", role: "user", content: [{ type: "image", image: "x" }] },
  { id: "a3", role: "assistant", content: [] },
];

test("turn ids run from the chosen prompt to the end of the branch, in order", () => {
  assert.deepEqual(collectRewindTurnIds(branch, "u1"), ["u1", "u2", "u3"]);
  assert.deepEqual(collectRewindTurnIds(branch, "u2"), ["u2", "u3"]);
  assert.deepEqual(collectRewindTurnIds(branch, "u3"), ["u3"]);
});

test("an assistant id or a message off the branch yields no turns", () => {
  assert.deepEqual(collectRewindTurnIds(branch, "a1"), []);
  assert.deepEqual(collectRewindTurnIds(branch, "missing"), []);
});

test("the picker lists prompts newest first on one line", () => {
  assert.deepEqual(rewindPickerEntries(branch), [
    { id: "u3", text: "", preview: "" },
    { id: "u2", text: "second line", preview: "second line" },
    { id: "u1", text: "first", preview: "first" },
  ]);
  const long = rewindPickerEntries([
    { id: "u", role: "user", content: "x".repeat(200) },
  ]);
  assert.ok(long[0].preview.length <= 80);
  assert.ok(long[0].preview.endsWith("…"));
  // The confirm dialog quotes the whole prompt and clamps it by lines instead.
  assert.equal(long[0].text, "x".repeat(200));
});

test("a cut preview never ends in half an emoji", () => {
  assert.equal(
    userPromptPreview(`${"x".repeat(78)}😀 tail`),
    `${"x".repeat(78)}…`,
  );
  assert.equal(
    userPromptPreview(`${"x".repeat(77)}😀 tail`),
    `${"x".repeat(77)}😀…`,
  );
});


test("user_message_id is omitted without a user message", () => {
  assert.deepEqual(userMessageIdRequestField("m1"), { user_message_id: "m1" });
  assert.deepEqual(userMessageIdRequestField(undefined), {});
  assert.deepEqual(userMessageIdRequestField(""), {});
});

test("the completion payload carries user_message_id on the local and external tool paths", () => {
  const adapter = readSrc("features/chat/api/chat-adapter.ts");
  assert.match(
    adapter,
    /const userMessageIdField = userMessageIdRequestField\(\s*resolvedThreadId && isThreadIncognito\(resolvedThreadId\)\s*\? undefined\s*: generationUserMessage\?\.id,?\s*\);/,
  );
  // Local body (also the durable run's requestPayload): beside thread_id.
  assert.match(
    adapter,
    /\.\.\.\(resolvedThreadId \? \{ thread_id: resolvedThreadId \} : \{\}\),\s*\.\.\.userMessageIdField,\s*\.\.\.\(useAdapter === undefined/,
  );
  // External provider with Studio-run tools: beside session_id.
  assert.match(
    adapter,
    /\? \{ session_id: sandboxSessionId \}\s*: \{\}\),\s*\.\.\.userMessageIdField,/,
  );
  // The durable run posts the same requestPayload, so the field rides inside it, not beside it.
  assert.match(
    adapter,
    /userMessageId: generationUserMessage!\.id,\s*assistantMessageId: unstable_assistantMessageId!,\s*requestPayload,/,
  );
});

test("the composer opens the rewind picker instead of sending /rewind", () => {
  const thread = readSrc("components/assistant-ui/thread.tsx");
  const submit = thread.slice(
    thread.indexOf("const handleSubmit = useCallback("),
  );
  const intercept = submit.indexOf("isRewindCommand(composerText)");
  assert.ok(intercept > 0);
  assert.ok(intercept < submit.indexOf("if (disabled || shouldBlockSend())"));
  assert.ok(intercept < submit.indexOf("interceptSend(event)"));
  assert.match(
    thread,
    /<ForkMessageButton \/>\s*<RewindMessageButton \/>/,
  );
});

test("only a changed file is a question; every answer is one press", () => {
  const dialog = readSrc("components/assistant-ui/rewind-dialog.tsx");
  assert.match(dialog, /if \(known \|\| !hasChanges \|\| result === null\) return null;/);
  for (const mode of ["both", "conversation", "files"]) {
    assert.match(dialog, new RegExp(`void rewind\\("${mode}"\\)`));
  }
  // The answer is kept only when asked to, and /rewind asks regardless.
  assert.match(dialog, /if \(dontAsk && mode !== "files"\) setUsual\(mode === "both" \? "undo" : "keep"\);/);
  assert.match(dialog, /alwaysAsk \|\| usual === "ask"/);
});

test("an all-skipped rewind still says which files stay, though it skips the dialog", () => {
  const dialog = readSrc("components/assistant-ui/rewind-dialog.tsx");
  const effect = dialog.slice(dialog.indexOf("if (!known) return;"));
  const warn = effect.indexOf('toast.warning(t("rewind.filesNotRestored"');
  const go = effect.indexOf("void rewind(known);");
  assert.ok(warn > 0 && go > 0 && warn < go);
  assert.match(effect, /result\.conflicts\.length \+ result\.untracked\.length/);
});

const FILES = { restored: ["cart.py"], deleted: [], recreated: [], conflicts: ["notes.md"], untracked: [], errors: [], undo_turn_id: null };

test("the model hears of files that are not as its chat left them, and of nothing else", () => {
  assert.equal(rewindNote(null, true), null);
  assert.match(rewindNote(FILES, true) ?? "", /were kept: cart\.py, notes\.md\./);
  const undone = rewindNote(FILES, false) ?? "";
  assert.match(undone, /except in these files: notes\.md\./);
  assert.ok(!undone.includes("cart.py"));
  assert.equal(rewindNote({ ...FILES, conflicts: [] }, false), null);
  const many = rewindNote({ ...FILES, restored: Array.from({ length: 20 }, (_, i) => `f${i}`), conflicts: [] }, true) ?? "";
  assert.match(many, /f11 and 8 more/);
});

test("when only the files of an answer are undone, the model hears which and what stayed", () => {
  const note = undoneNote(FILES) ?? "";
  assert.match(note, /as they were before: cart\.py\./);
  assert.match(note, /could not be undone: notes\.md\./);
  assert.ok(!(undoneNote({ ...FILES, conflicts: [] }) ?? "").includes("could not"));
  assert.equal(undoneNote({ ...FILES, restored: [] }), null);
});

test("only a rewind's note is read from a message, not a quotation", () => {
  const carrying = (quote: unknown) => carriedNote({ metadata: { custom: { quote } } });
  assert.equal(carrying({ text: "note", messageId: REWIND_NOTE }), "note");
  assert.equal(carrying({ text: "note", messageId: "m1" }), null);
  assert.equal(carriedNote({}), null);
});

test("a rewound chat is not filled up again from its saved copy", () => {
  assert.match(readSrc("features/chat/runtime-provider.tsx"), /runningAtRead: runningAtRead \|\| isRewound\(/);
});
