// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { madeFiles } from "../src/features/chat/lib/made-files.ts";

const call = (toolCallId: string, toolName: string, result: unknown) => ({ type: "tool-call", toolCallId, toolName, result });
const ran = (names: string[], images: string[] = []) => ({
  text: "ok",
  sessionId: "chat",
  images,
  files: names.map((name) => ({ name, size: 10 })),
});
const names = (parts: Parameters<typeof madeFiles>[0]) => madeFiles(parts, "chat").map(({ name }) => name);

test("each file stands once, with the call that wrote it last", () => {
  const files = madeFiles(
    [
      call("a", "python", ran(["plan.docx", "list.xlsx"])),
      { type: "text", text: "One more change." },
      call("b", "python", ran(["plan.docx"])),
    ],
    "chat",
  );
  assert.deepEqual(files.map(({ name, made }) => [name, made]), [["list.xlsx", "a"], ["plan.docx", "b"]]);
});

test("a file that was only changed is there to open as well", () => {
  const edited = "Edited ./site/index.html (1 replacement)\n@@ -1 +1 @@";
  assert.deepEqual(madeFiles([call("a", "edit_file", edited)], "chat"), [
    { name: "site/index.html", size: null, sessionId: "chat", made: "a", picture: false },
  ]);
  assert.deepEqual(names([call("a", "edit_file", "Error: './x' was not found.")]), []);
});

test("a drawn picture is shown unless the answer shows it already", () => {
  const drew = call("a", "python", ran(["chart.png", "data.csv"], ["chart.png"]));
  assert.deepEqual(madeFiles([drew], "chat").map(({ name, picture }) => [name, picture]), [
    ["chart.png", true],
    ["data.csv", false],
  ]);
  assert.deepEqual(names([drew, { type: "text", text: "![Sales](chart.png)" }]), ["data.csv"]);
});

test("generated pictures and other people's tools are not among them", () => {
  assert.deepEqual(names([call("a", "generate_image", ran(["cat.png"])), call("b", "mcp__x__y", ran(["x.txt"]))]), []);
});
