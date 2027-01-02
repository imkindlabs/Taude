// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { type FoundEdit, askedChange, chatEdits, editsByFile, editsOfMessage, foldContext, foundEdits, isEditReceipt, lineDiff, unifiedDiff, writtenSoFar } from "../src/features/chat/lib/chat-edits.ts";
import { stableList } from "../src/features/chat/lib/stable-list.ts";

const res = (text: string, extra = {}) => ({ text, sessionId: "project-p1", images: [], ...extra });
const edit = (path: string, old_string: string, new_string: string, extra = {}) => ({ path, edits: [{ old_string, new_string, ...extra }] });
let calls = 0;
const call = (args: { path: string }, result: unknown = res(`Edited ./${args.path} (1 replacement)`), extra = {}) => ({
  type: "tool-call", toolCallId: `c${++calls}`, toolName: "edit_file", args, result, ...extra,
});
const editsIn = (...turns: unknown[][]) => chatEdits(turns.map((content, index) => ({ id: `m${index + 1}`, content })), "project-p1");

test("each changed file is one entry, the latest changed first, and a reply shows its own counts", () => {
  const files = editsIn([call(edit("src/app.py", "", "a\nb\n")), call(edit("README.md", "old", "new"))], [call(edit("src/app.py", "b", "B\nC"))]);
  const brief = (list: typeof files) => list.map((file) => [file.dir, file.name, file.created, file.added, file.removed]);
  assert.deepEqual(brief(files), [["src", "app.py", true, 4, 1], ["", "README.md", false, 1, 1]]);
  assert.deepEqual(brief(editsOfMessage(files, "m2")), [["src", "app.py", false, 2, 1]]);
});

test("only edits that succeeded in this folder count", () => {
  const change = (path: string) => edit(path, "a", "b");
  const files = editsIn([
    call(change("a.py"), "Error: 'a.py' does not exist."),
    call(change("plan.py"), "Not run: Plan only is on, so nothing may be changed."),
    call(change("twice.py"), "Unsloth did not run this call because an identical one had already completed."),
    call(change("denied.py"), "The user denied this tool call."),
    { ...call(change("c.py")), result: undefined },
    call(change("d.py"), undefined, { isError: true }),
    call(change("old.py"), res("Edited ./old.py (1 replacement)", { sessionId: "thread-1" })),
    call(edit("/tmp/away.py", "", "a"), res("Created away.py (1 lines)")),
    call({ path: "../up.txt" }, "ok", { toolName: "write_file" }),
    call(edit("/mnt/data/plot.py", "", "a"), res("Created plot.py (1 lines)", { files: [{ name: "out/plot.py" }] })),
    call(change("legacy.py"), "Edited ./legacy.py (1 replacement)"),
  ]);
  assert.deepEqual(files.map((file) => file.path), ["legacy.py", "out/plot.py"]);
});

test("diffs ignore Windows line endings and fold long unchanged runs", () => {
  const [windows] = editsIn([call(edit("a.py", "one\r\ntwo\r\n", "one\nTWO\n"))]);
  assert.deepEqual([windows?.added, windows?.removed], [1, 1]);
  const before = Array.from({ length: 20 }, (_, index) => `line ${index}`);
  const hunks = foldContext(lineDiff(before, before.map((line, index) => ([2, 17].includes(index) ? "changed" : line))));
  assert.deepEqual(hunks.map((hunk) => hunk.map((line) => line.kind).join("")), ["  -+   ", "   -+  "]);
});

test("an edit carries the line numbers its receipt reports, and none it cannot place", () => {
  const numbered = res("Edited ./app.py (1 replacement)\n@@ -5,4 +5,5 @@\n def total(df):\n     x = 1\n+    df = df.dropna()\n     return df\n ");
  const [old, next] = ["    return df", "    df = df.dropna()\n    return df"];
  for (const [args, expected, result = numbered] of [
    [edit("app.py", `    x = 1\n${old}`, `    x = 1\n${next}`), ["@@ -6 +6 @@ edit 1"]],
    [{ path: "app.py", edits: [...edit("", old, next).edits, ...edit("", "a", "b").edits] }, ["@@ -7 +7 @@ edit 1", "@@ edit 1 @@"]],
    [edit("app.py", old, next, { replace_all: true }), ["@@ edit 1, every match @@"]],
    [edit("new.py", "", "a\nb"), ["@@ -1 +1 @@ edit 1"], res("Created new.py (2 lines)")],
  ] as [{ path: string }, string[], unknown?][]) {
    const [file] = editsIn([call(args, result)]);
    assert.deepEqual(file && unifiedDiff(file).split("\n").filter((line) => line.startsWith("@@")), expected);
  }
});

test("a streamed token diffs no finished edit again, and a new one is found", () => {
  const stable = stableList<FoundEdit>();
  const read = (content: unknown[], id = "a") => {
    const live = { id, content };
    return stable(foundEdits([live], live));
  };
  const one = call(edit("a.ts", "x", "y"));
  const first = read([one, { type: "text", text: "H" }]);
  assert.equal(read([one, { type: "text", text: "Hi" }]), first);
  const both = read([one, call(edit("b.ts", "x", "y"))]);
  assert.equal(both[0], first[0]);
  assert.deepEqual(editsByFile(both, "project-p1").map((file) => file.path), ["b.ts", "a.ts"]);
  assert.equal(read([one], "saved")[0]?.edit.messageId, "saved");
});

test("a change is shown as lines before it is allowed, wherever its file lies", () => {
  assert.deepEqual(askedChange("edit_file", edit("C:\\shop\\app.py", "a\nb", "a\nc")), {
    path: "C:\\shop\\app.py",
    diff: "--- a/C:\\shop\\app.py\n+++ b/C:\\shop\\app.py\n@@ edit 1 @@\n a\n-b\n+c",
  });
  assert.match(askedChange("edit_file", edit("a.py", "a", "b", { replace_all: true }))?.diff ?? "", /@@ edit 1, every match @@/);
  assert.match(askedChange("edit_file", edit("a.py", "", "a\nb"))?.diff ?? "", /^--- \/dev\/null\n.*\n@@ -1 \+1 @@ edit 1\n\+a\n\+b$/);
  assert.match(askedChange("write_file", { path: "a.py", content: "x" })?.diff ?? "", /\n\+x$/);
});

test("a call that its lines would not tell in full is left to be shown as it was sent", () => {
  for (const args of [
    null,
    {},
    { path: "", edits: [{ old_string: "", new_string: "x" }] },
    { path: "a.py", edits: "[]" },
    { path: "a.py", edits: [{ old_string: "a", new_string: "b" }, null] },
    { path: "a.py", edits: [{ old_string: "a", new_string: "b" }, { old_string: "c" }] },
    { path: "a.py", edits: [{ old_string: "a", new_string: "b", replace_all: "true" }] },
    { path: "a.py", edits: [{ old_string: "a\r\n", new_string: "a\n" }] },
  ])
    assert.equal(askedChange("edit_file", args), null, JSON.stringify(args));
});

test("a change still being written shows its newest text, and a receipt is told from an error", () => {
  assert.equal(writtenSoFar("edit_file", { edits: [{ new_string: "one" }, { old_string: "x", new_string: "tw" }] }), "tw");
  assert.equal(writtenSoFar("edit_file", { path: "a" }), "");
  assert.equal(writtenSoFar("write_file", { content: "hel" }), "hel");
  assert.equal(isEditReceipt(res("Edited ./a.py (2 replacements)\n@@ -1 +1 @@")), true);
  assert.equal(isEditReceipt("Created ./a.py (3 lines)"), true);
  assert.equal(isEditReceipt("Error: 'a.py' does not exist."), false);
});
