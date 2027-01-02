// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import * as activity from "../src/features/chat/lib/activity.ts";
import { stableList } from "../src/features/chat/lib/stable-list.ts";
import { en } from "../src/i18n/locales/en.ts";
import { readSrc } from "./helpers/kit.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

const tr: activity.ActivityTranslate = (key, values = {}) => {
  const text = key.split(".").reduce<unknown>((node, part) => (node as Record<string, unknown>)[part], en.chatExtras.activity);
  assert.equal(typeof text, "string", `missing chatExtras.activity.${key}`);
  return (text as string).replace(/\{(\w+)\}/g, (_, name: string) => String(values[name] ?? ""));
};
const tool = (toolName: string, args: unknown, result?: unknown, isError?: boolean) => ({ type: "tool-call", toolCallId: toolName, toolName, args, result, isError });
const turn = (id: string, ...content: unknown[]) => ({ id, content });
const say = (...args: Parameters<typeof activity.chatToolActivity>) => activity.chatToolActivity(...args).map((item) => activity.describeActivity(item, tr));

test("each call reads as a verb and an object, and a failure in plain words; bookkeeping tools stay out", () => {
  const edits = [{ old_string: "a\nb\nc", new_string: "a\nB\nc\nd" }];
  const cases: [string, unknown, unknown, string | null, boolean?][] = [
    ["web_search", { query: "Qwen4 pricing\nmore" }, "ok", "Searched the web for Qwen4 pricing"],
    ["web_search", { url: "https://go.dev/blog" }, "Error handling in Go", "Read go.dev"],
    ["update_todos", { todos: [] }, "Task list updated", null],
    ["edit_file", { path: "src/app.py", edits }, "Edited ./src/app.py (1 replacement)", "Edited app.py (+2 −1)"],
    ["edit_file", { path: "src/new.py", edits: [{ old_string: "", new_string: "a\nb\n" }] }, "Created", "Created new.py (+2)"],
    ["python", {}, { text: "", files: [{ name: "chart.png" }] }, "Created chart.png"],
    ["python", {}, "Exit code 1:\nTraceback", "Python failed with an error"],
    ["python", {}, "Error: 0.02\nBlocked: 0", "Ran Python"],
    ["python", {}, "Error: unsafe code detected (os.system). Rewrite it.", "Couldn't run Python"],
    ["terminal", { command: "sudo ls" }, "Blocked command(s) for safety: sudo", "Couldn't run sudo ls"],
    ["terminal", { command: "python shot.py" }, "Not run: commands only run inside the sandbox that keeps them in this folder.", "Couldn't run python shot.py"],
    ["edit_file", { path: "src/cart.py", edits: [] }, "Not run: Plan only is on, so nothing may be changed.", "Couldn't edit cart.py"],
    ["terminal", { command: "npm test" }, "Not run: Plan only is on, so nothing may be changed.", "Couldn't run npm test"],
    ["terminal", { command: "sleep 99" }, "tick\nExecution timed out after 60 seconds.", "sleep 99 failed with an error"],
    ["mcp__files__read", {}, "ok", "Used files · read"],
    ["browser_navigate", { url: "localhost:3000" }, "r", "Couldn't open localhost", true],
  ];
  for (const [name, args, result, line, isError] of cases) assert.deepEqual(say([turn("m", tool(name, args, result, isError))]), line ? [line] : []);
});

test("a call runs only while its turn streams; one left without a result was stopped", () => {
  const live = turn("m", tool("python", { code: "import matplotlib.pyplot as plt" }));
  assert.deepEqual([say([live], live), say([live])], [["Creating a chart in Python…"], ["Ran Python · stopped"]]);
});

test("edits group by path, not name, and a group keeps its id as newer steps join it", () => {
  const step = (id: string, path: string, delta: [number, number]) => ({ id, kind: "edit", subject: path.slice(2), path, delta, state: "done" }) as const;
  const [first, again, other] = [step("1", "a/x.ts", [2, 1]), step("2", "a/x.ts", [3, 0]), step("3", "b/x.ts", [0, 2])];
  assert.equal(activity.describeGroup([first, again], tr), "Edited x.ts (+5 −1)");
  assert.equal(activity.describeGroup([first, other], tr), "Edited 2 files (+2 −3) · x.ts");
  for (const steps of [[first], [again, first], [other, again, first]]) assert.deepEqual(activity.groupActivity(steps).map(({ id }) => id), ["1"]);
});

test("a run of calls is one line: each kind once, the lines changed and the failures added up", () => {
  const edit = (path: string, from: string, to: string) => tool("edit_file", { path, edits: [{ old_string: from, new_string: to }] }, "Edited");
  const message = { id: "m", parts: [
    { type: "text", text: "On it" },
    edit("a/x.py", "one", "one\ntwo"),
    tool("terminal", { command: "pytest" }, "Exit code 1:\nboom"),
    edit("a/x.py", "two", "2"),
    edit("b/y.py", "", "new"),
    tool("terminal", { command: "pytest" }, "ok"),
    tool("view_image", { path: "out/shot.png" }, "ok"),
  ] };
  const steps = activity.runActivity(message, 1, 6, false);
  assert.deepEqual(steps.map(({ part }) => part), [1, 2, 3, 4, 5, 6]);
  assert.deepEqual(activity.describeRun(steps, tr), { text: "Edited x.py · Ran pytest · Created y.py · Viewed shot.png", failed: 1, delta: [3, 1] });
  assert.deepEqual(activity.describeRun(steps.slice(1, 2), tr), { text: "pytest failed with an error", failed: 0, delta: [0, 0] });
  const live = activity.runActivity({ ...message, parts: [tool("terminal", { command: "npm test" })] }, 0, 0, true);
  assert.equal(activity.describeRun(live, tr).text, "Running npm test…");
  const twice = activity.runActivity({ ...message, parts: [2, 2].map((at) => message.parts[at]) }, 0, 1, false);
  assert.deepEqual(activity.describeRun(twice, tr), { text: "Ran 2 commands", failed: 2, delta: [0, 0] });
});

test("a step says in plain words what is coming before its first detail is written", () => {
  const says = (toolName: string, args: object, state: "running" | "done" = "running") =>
    activity.callInWords(toolName, args, state === "done" ? "ok" : undefined, state, tr)?.line;
  assert.equal(says("edit_file", {}), "Writing a file…");
  assert.equal(says("edit_file", { edits: [{ old_string: "" }] }), "Writing a file…");
  assert.equal(says("edit_file", { path: "a/x.py" }), "Editing x.py…");
  assert.equal(says("terminal", {}), "Running a command…");
  assert.equal(says("view_image", {}), "Viewing an image…");
  assert.equal(says("read_file", {}), "Reading a file…");
  assert.equal(says("terminal", {}, "done"), "Used terminal");
});

test("looking at the files says whether one was read, all were listed or a text was searched", () => {
  const read = (args: object, result?: string) => tool("read_file", args, result);
  const message = { id: "m", parts: [
    read({ path: "." }, "Files in .:\nsrc/"),
    read({ path: "src" }, "Files in src:\na.py (1 KB)"),
    read({ path: "src/a.py" }, "src/a.py (1 lines):\nx"),
    read({ path: ".", find: "total" }, "src/a.py:1: total"),
    read({ path: "gone.py" }, "Error: there is no file 'gone.py'."),
  ] };
  const steps = activity.runActivity(message, 0, 4, false);
  assert.deepEqual(steps.map((step) => activity.describeActivity(step, tr)), [
    "Listed the files", "Listed the files", "Read a.py", "Searched the files for total", "Couldn't open gone.py",
  ]);
  assert.equal(activity.describeRun(steps.slice(0, 4), tr).text, "Listed 2 folders · Read a.py · Searched the files for total");
});

test("a step that finishes changes only the newest chunk of the list, so the other rows are not drawn again", () => {
  const steps = Array.from({ length: 45 }, (_, at) => ({ id: `${at}`, kind: at % 2 ? "python" : "search", subject: "x", state: "done" }) as const);
  const chunks = (count: number) => activity.chunkFromOldest(activity.groupActivity(steps.slice(0, count).reverse()), 20);
  const [before, after] = [chunks(44), chunks(45)];
  assert.deepEqual([before, after].map((list) => list.map((chunk) => chunk.length)), [[4, 20, 20], [5, 20, 20]]);
  assert.deepEqual(after.map((chunk, at) => activity.sameGroups(chunk, before[at])), [false, true, true]);
  assert.deepEqual(after.flat().map(({ id }) => id), activity.groupActivity([...steps].reverse()).map(({ id }) => id));
  assert.deepEqual([chunks(40).length, chunks(41).length, chunks(0).length], [2, 3, 0]);
});

test("a cancelled research run reads as stopped, and the approved call that started a run is not listed twice", () => {
  assert.deepEqual(["running", "completed", "failed", "cancelled"].map(activity.researchState), ["running", "done", "failed", "stopped"]);
  const research = tool("deep_research", { question: "llamas" }, "ok");
  const calls = activity.chatToolActivity([turn("m1", research), turn("m2", research, tool("python", {}, "ok"))]);
  const left = (run: string | null) => activity.withoutResearchCall(calls, run).map((item) => item.messageId + item.kind);
  assert.deepEqual([left("m2"), left(null).length], [["m1research", "m2python"], 3]);
});

test("a streamed token hands back the same list, and a call that moves, ends or stops does not", () => {
  const stable = stableList<activity.ToolActivity>();
  let reads = 0;
  const done = { ...tool("edit_file", {}, "ok"), get args() { reads += 1; return { path: "a.ts", edits: [] }; } };
  const open = { ...tool("terminal", { command: "ls" }), toolCallId: "t" };
  const read = (content: unknown[], running = true) => {
    const live = { id: "a", content };
    return stable(activity.chatToolActivity([turn("u"), live], running ? live : undefined));
  };
  const first = read([done, open, { type: "text", text: "H" }]);
  assert.deepEqual(first.map((item) => item.state), ["done", "running"]);
  assert.equal(read([done, open, { type: "text", text: "Hi" }]), first);
  assert.equal(reads, 1, "a finished call is read once");
  assert.deepEqual(read([{ type: "text", text: "H" }, done, open]).map((item) => item.part), [1, 2]);
  assert.deepEqual(read([done, { ...open, result: "ok" }]).map((item) => item.state), ["done", "done"]);
  assert.deepEqual(read([done, open], false).map((item) => item.state), ["done", "stopped"]);
});

test("the steps of the last answer stand apart from those before it, newest first, and what runs from both", () => {
  const calls = activity.chatToolActivity([turn("a", tool("python", {}, "ok"), tool("terminal", { command: "ls" }, "ok")), turn("b", tool("web_fetch", { url: "x.org" }, "ok"))]);
  const side = { id: "side", state: "running" as const };
  const ids = (answer: string | null) => {
    const { running, finished, earlier } = activity.stepsOfAnswer([...calls, side], answer);
    return [running, finished, earlier].map((list) => list.map(({ id }) => id));
  };
  assert.deepEqual(ids("b"), [["side"], ["b:web_fetch"], ["a:terminal", "a:python"]]);
  assert.deepEqual(ids("a"), [["side"], ["a:terminal", "a:python"], ["b:web_fetch"]]);
  assert.deepEqual(ids(null)[1], []);
});

test("only an error is a failed answer; what the person or a limit ended has stopped", () => {
  const ended = (type: string, reason?: string) => activity.answerState({ status: { type, reason } }, false);
  assert.equal(activity.answerState({ status: { type: "incomplete", reason: "error" } }, true), "running");
  assert.deepEqual([ended("complete"), ended("incomplete", "error"), ended("incomplete", "cancelled"), ended("incomplete", "length")], ["done", "failed", "stopped", "stopped"]);
  assert.equal(activity.answerState({}, false), "done");
});

test("a command that ran and failed is told apart from one that could not start", () => {
  const failed = (result: string) => activity.ranAndFailed(activity.chatToolActivity([turn("m", tool("terminal", { command: "npm test" }, result))])[0]!);
  assert.deepEqual([failed("Exit code 1: 2 failed"), failed("Error: the command was blocked"), failed("all good")], [true, false, false]);
});

test("a step keeps its time when it ends, and the wait for an answer does not count", () => {
  const clock = activity.stepClock();
  const at = (now: number, state: "running" | "done", ...waiting: string[]) => clock.follow([{ id: "a", state }], new Set(waiting), now * 1000);
  at(0, "running", "a");
  assert.equal(clock.runs("a", 60_000), 0);
  at(60, "running");
  assert.equal(clock.runs("a", 75_000), 15);
  at(81, "done");
  at(90, "done");
  assert.equal(clock.took("a"), 21);
  clock.follow([{ id: "b", state: "done" }], new Set(), 99_000);
  assert.deepEqual([clock.took("a"), clock.took("b")], [21, 0]);
});

test("Allow and Deny stay in the chat: the column only leads there", () => {
  assert.doesNotMatch(readSrc("features/chat/components/activity.tsx"), /ToolConfirmationControls|resolveToolConfirmation/);
});

test("a time counts in seconds, then as a clock", () => {
  const { lasted } = loadWithStubs<typeof import("../src/lib/lasted.ts")>(new URL("../src/lib/lasted.ts", import.meta.url), {});
  const say = (seconds: number) => lasted(seconds, (key, values) => `${key.split(".").at(-1)} ${values?.seconds}`);
  assert.deepEqual([45, 60, 216, 3850].map(say), ["secondsShort 45", "1:00", "3:36", "1:04:10"]);
});
