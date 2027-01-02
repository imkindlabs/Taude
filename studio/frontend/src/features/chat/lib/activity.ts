// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { formatMcpToolName } from "../utils/mcp-tool-name.ts";
import { lineCounts } from "./chat-edits.ts";
import { TASK_LIST_TOOL } from "./task-list.ts";
import { READ_TERMINAL_TOOL } from "./terminal-tool.ts";

export type ActivityState = "running" | "done" | "failed" | "stopped";

export type ActivityKind =
  | "search"
  | "read"
  | "browse"
  | "edit"
  | "create"
  | "python"
  | "terminal"
  | "image"
  | "video"
  | "canvas"
  | "look"
  | "file"
  | "find"
  | "list"
  | "docs"
  | "research"
  | "skill"
  | "remember"
  | "forget"
  | "ask"
  | "browser"
  | "background"
  | "console"
  | "tool";

export type ToolActivity = {
  id: string;
  messageId: string;
  callId?: string;
  part: number;
  tool: string;
  kind: ActivityKind;
  subject: string;
  path?: string;
  action?: string;
  files?: string[];
  delta?: [number, number];
  /** A GitHub call, put into words where it is shown, in the language of that moment. */
  github?: Args;
  state: ActivityState;
};

type PartLike = {
  type?: string;
  toolName?: unknown;
  toolCallId?: unknown;
  args?: unknown;
  result?: unknown;
  isError?: unknown;
};
type MessageLike = { id: string; content: readonly unknown[] };
type Args = Record<string, unknown>;

const HIDDEN_TOOLS = new Set([
  TASK_LIST_TOOL,
  "read_skill",
  "search_conversation",
]);
const MEMORY_READ = /^(read|view|get|recall|search|list)_memor(y|ies)$/;

export function isHiddenTool(tool: string): boolean {
  return HIDDEN_TOOLS.has(tool) || MEMORY_READ.test(tool);
}

// tool_call_parser.py's TOOL_ERROR_PREFIXES, less two a program's own output can start with.
const ERROR_PREFIXES = [
  "Error:",
  "Search failed",
  "Execution error:",
  "Blocked:",
  "Failed to fetch",
  "Failed to resolve",
  "No query provided",
];

// A run that worked returns what it printed, "Error: 0.02" included, so only the app's own wordings count.
const RUN_FAILED = /^Exit code -?\d+:|(?:^|\n)Execution timed out after \d+ seconds\.\s*$/;
const NEVER_RAN =
  /^(?:Not run: (?:commands only|Plan only)|Execution error:|Blocked command\(s\) for safety:|Error: (?:unsafe code detected|the (?:code|command)\b))/;
const RUN_TOOLS = new Set(["python", "code_execution", "terminal"]);
/** In Plan only nothing may change, so a call that would have is answered with this and never runs. */
const PLAN_ONLY = "Not run: Plan only is on";
/** The server's own words for a call it left out: one too many, the same one again, a tool that is off. */
const LEFT_OUT = /^\w+ did not (?:run|execute|show) this\b/;

function resultText(result: unknown): string {
  if (typeof result === "string") return result;
  if (result && typeof result === "object") {
    const text = (result as { text?: unknown }).text;
    if (typeof text === "string") return text;
  }
  return "";
}

function failed(part: PartLike): boolean {
  if (part.isError === true) return true;
  const text = resultText(part.result).trimStart();
  if (RUN_TOOLS.has(part.toolName as string)) return RUN_FAILED.test(text) || NEVER_RAN.test(text);
  return text.startsWith(PLAN_ONLY) || ERROR_PREFIXES.some((prefix) => text.startsWith(prefix));
}

const leftOut = (result: unknown): boolean => LEFT_OUT.test(resultText(result).trimStart());

const neverRan = (result: unknown): "refused" | undefined =>
  NEVER_RAN.test(resultText(result).trimStart()) ? "refused" : undefined;

function str(args: Args, key: string): string {
  const value = args[key];
  return typeof value === "string" ? value.trim() : "";
}

export function clip(text: string, max = 80): string {
  const line = text.split("\n")[0]?.trim() ?? "";
  return line.length > max ? `${line.slice(0, max - 1).trimEnd()}…` : line;
}

export function hostOf(url: string): string {
  try {
    return new URL(
      url.includes("://") ? url : `https://${url}`,
    ).hostname.replace(/^www\./, "");
  } catch {
    return clip(url, 60);
  }
}

function baseName(path: string): string {
  return path.split(/[\\/]/).filter(Boolean).at(-1) ?? path;
}

export function editDelta(edits: unknown): [number, number] | undefined {
  if (!Array.isArray(edits)) return undefined;
  let added = 0;
  let removed = 0;
  for (const edit of edits) {
    if (!edit || typeof edit !== "object") continue;
    const [more, fewer] = lineCounts(String((edit as Args).old_string ?? ""), String((edit as Args).new_string ?? ""));
    added += more;
    removed += fewer;
  }
  return [added, removed];
}

function madeFiles(result: unknown): string[] | undefined {
  if (!result || typeof result !== "object") return undefined;
  const files = (result as { files?: unknown }).files;
  if (!Array.isArray(files)) return undefined;
  const names = files
    .map((file) =>
      file && typeof file === "object"
        ? (file as { name?: unknown }).name
        : undefined,
    )
    .filter(
      (name): name is string => typeof name === "string" && name.length > 0,
    )
    .map(baseName);
  return names.length ? names : undefined;
}

const CHART_CODE =
  /\b(matplotlib|pyplot|seaborn|plotly|altair|bokeh)\b|\bplt\.|\.plot\(/;

const BROWSER_ACTIONS: Record<string, string> = {
  browser_click: "click",
  browser_drag: "click",
  browser_move_mouse: "click",
  browser_select: "click",
  browser_type: "type",
  browser_scroll: "scroll",
  browser_press_key: "key",
  browser_snapshot: "look",
  browser_screenshot: "look",
  browser_find: "look",
  browser_read_file: "look",
  browser_evaluate: "script",
  browser_tabs: "tabs",
};

type Described = Omit<
  ToolActivity,
  "id" | "messageId" | "callId" | "part" | "tool" | "state"
>;

const PYTHON_FROM_TEXT = /^(?:\S*[\\/])?(?:python[\d.]*|py)(?:\.exe)?(?:\s+-\w+)*(?:\s+-)?\s*<<(?!<)/;
/** `cat > notes.md <<'EOF'` and what follows: only the command itself tells something. */
const FROM_TEXT = /^([^\n]*?)\s*(?<!<)<<-?\s*(['"]?)[A-Za-z_]\w*\2[\s\S]*$/;

function humanToolName(tool: string): string {
  return formatMcpToolName(tool) ?? tool.replace(/_/g, " ");
}

export function describeCall(
  tool: string,
  rawArgs: unknown,
  result?: unknown,
): Described {
  const args = (rawArgs && typeof rawArgs === "object" ? rawArgs : {}) as Args;
  switch (tool) {
    case "web_search": {
      const url = str(args, "url");
      if (url) return { kind: "read", subject: hostOf(url) };
      return { kind: "search", subject: clip(str(args, "query")) };
    }
    case "web_fetch":
      return { kind: "read", subject: hostOf(str(args, "url")) };
    case "browser_navigate":
      return { kind: "browse", subject: hostOf(str(args, "url")) };
    case "edit_file": {
      const path = baseName(str(args, "path"));
      const edits = args.edits;
      const creates =
        Array.isArray(edits) &&
        edits.length === 1 &&
        !String((edits[0] as Args | undefined)?.old_string ?? "");
      return {
        kind: creates ? "create" : "edit",
        subject: path,
        path: str(args, "path").replace(/\\/g, "/").replace(/^\.\//, ""),
        delta: editDelta(edits),
      };
    }
    case "python":
    case "code_execution":
      return {
        kind: "python",
        subject: "",
        action: neverRan(result) ?? (CHART_CODE.test(str(args, "code")) ? "chart" : undefined),
        files: madeFiles(result),
      };
    case "terminal":
      // A script handed over as text has no name: its first line is only how it gets there.
      if (PYTHON_FROM_TEXT.test(str(args, "command")))
        return { kind: "python", subject: "", action: neverRan(result), files: madeFiles(result) };
      return {
        kind: "terminal",
        subject: clip(str(args, "command").replace(FROM_TEXT, "$1"), 60),
        action: neverRan(result),
        files: madeFiles(result),
      };
    case "generate_image":
      return { kind: "image", subject: clip(str(args, "prompt"), 60) };
    case "generate_video":
      return { kind: "video", subject: clip(str(args, "prompt"), 60) };
    case "render_html":
      return { kind: "canvas", subject: clip(str(args, "title"), 60) };
    case "view_image":
      return { kind: "look", subject: baseName(str(args, "path")) };
    case "read_file": {
      const find = str(args, "find").trim();
      if (find) return { kind: "find", subject: clip(find) };
      const path = str(args, "path").trim();
      const folder = path === "." || path.endsWith("/") || resultText(result).startsWith("Files in ");
      const subject = path === "." ? "" : baseName(path.replace(/[\\/]+$/, ""));
      return { kind: folder ? "list" : "file", subject };
    }
    case "search_knowledge_base":
      return { kind: "docs", subject: clip(str(args, "query")) };
    case "deep_research":
      return { kind: "research", subject: clip(str(args, "question")) };
    case "create_skill":
      return { kind: "skill", subject: str(args, "name") };
    case "update_memory":
      return args.value === null
        ? { kind: "forget", subject: str(args, "key").replace(/_/g, " ") }
        : { kind: "remember", subject: clip(str(args, "value")) };
    case "connect_app":
      return { kind: "tool", subject: clip(str(args, "name")) };
    case "github":
      return { kind: "tool", subject: "GitHub", github: args };
    case "ask_user":
      return { kind: "ask", subject: clip(str(args, "question")) };
    case READ_TERMINAL_TOOL:
      return { kind: "console", subject: "" };
    case "background_task":
      return {
        kind: "background",
        subject: "",
        action: str(args, "action") === "stop" ? "stop" : undefined,
      };
  }
  if (tool.startsWith("browser_"))
    return { kind: "browser", subject: "", action: BROWSER_ACTIONS[tool] };
  return { kind: "tool", subject: humanToolName(tool) };
}

/** The question a step asks before it may run, or null where only its name can be told. */
function wish({ kind, subject }: Described, tr: ActivityTranslate): string | null {
  if (kind === "python") return tr("wants.run", { subject: "Python" });
  if (!subject) return null;
  if (kind === "terminal") return tr("wants.command");
  return kind === "edit" || kind === "create" ? tr(`wants.${kind}`, { subject }) : null;
}

/** One call of the answer: what it is about, its line and the lines it changed, or null where only the name of its tool is known. */
export function callInWords(
  tool: unknown,
  args: unknown,
  result: unknown,
  status: string | undefined,
  tr: ActivityTranslate,
): { subject: string; line: string; wish: string | null; failed?: true; delta?: [number, number] } | null {
  // Anthropic's own code tool also edits files and runs commands, and its card says which.
  if (typeof tool !== "string" || tool === "code_execution") return null;
  const said = describeCall(tool, args, result);
  if (said.kind === "tool") return null;
  const state: ActivityState =
    status === "running"
      ? "running"
      : status === "incomplete" || (status === "complete" && result === undefined) || leftOut(result)
        ? "stopped"
        : failed({ toolName: tool, result })
          ? "failed"
          : "done";
  return {
    subject: said.kind === "console" ? tr("console.ask") : said.subject,
    wish: wish(said, tr),
    line: describeActivity({ ...said, delta: undefined, tool, state }, tr),
    ...(state === "failed" ? { failed: true } : {}),
    ...(state === "done" ? { delta: said.delta } : {}),
  };
}

const settled = new WeakMap<object, ToolActivity[]>();

// A streamed token makes a new message out of the same parts, so each part is read once.
const known = new WeakMap<object, ToolActivity>();

function partActivity(messageId: string, part: PartLike, index: number, live: boolean): ToolActivity | null {
  if (part?.type !== "tool-call" || typeof part.toolName !== "string") return null;
  // Local tool ids ("call_0") restart each turn.
  const id = `${messageId}:${typeof part.toolCallId === "string" ? part.toolCallId : index}`;
  const waiting = live ? "running" : "stopped";
  const pending = part.result === undefined;
  const last = known.get(part);
  if (last?.id === id && last.part === index && (!pending || last.state === waiting)) return last;
  const item: ToolActivity = {
    id,
    messageId,
    ...(typeof part.toolCallId === "string"
      ? { callId: part.toolCallId }
      : {}),
    part: index,
    tool: part.toolName,
    ...describeCall(part.toolName, part.args, part.result),
    state: pending ? waiting : leftOut(part.result) ? "stopped" : failed(part) ? "failed" : "done",
  };
  known.set(part, item);
  return item;
}

function messageActivity(message: MessageLike, live: boolean): ToolActivity[] {
  return message.content.flatMap((raw, index) => {
    const item = partActivity(message.id, raw as PartLike, index, live);
    return item && !isHiddenTool(item.tool) ? [item] : [];
  });
}

/** The calls of one run, from part `start` to part `end`. */
export function runActivity(
  message: { id: string; parts: readonly unknown[] },
  start: number,
  end: number,
  live: boolean,
): ToolActivity[] {
  return message.parts
    .slice(start, end + 1)
    .flatMap((part, at) => partActivity(message.id, part as PartLike, start + at, live) ?? [])
    // Drawn under the answer instead, see AnswerProgress.
    .filter((step) => step.tool !== TASK_LIST_TOOL);
}

export function chatToolActivity(
  messages: readonly MessageLike[],
  live?: MessageLike,
): ToolActivity[] {
  return messages.flatMap((message) => {
    if (message === live) return messageActivity(message, true);
    let items = settled.get(message);
    if (!items) {
      items = messageActivity(message, false);
      settled.set(message, items);
    }
    return items;
  });
}

/** Newest first: what runs, what this answer has done and what the ones before it did. */
export function stepsOfAnswer<T extends { messageId?: string; state: ActivityState }>(
  items: readonly T[],
  answerId: string | null,
) {
  const newestFirst = [...items].reverse();
  const over = newestFirst.filter((item) => item.state !== "running");
  return {
    running: newestFirst.filter((item) => item.state === "running"),
    finished: over.filter((item) => item.messageId === answerId),
    earlier: over.filter((item) => item.messageId !== answerId),
  };
}

/** How long steps take, in seconds. The chat keeps no times, so only a step that ends while it is open has one. */
export function stepClock() {
  const startedAt = new Map<string, number>();
  const took = new Map<string, number>();
  const seconds = (id: string, now: number) => Math.floor((now - (startedAt.get(id) ?? now)) / 1000);
  return {
    took: (id: string) => took.get(id) ?? 0,
    runs: seconds,
    /** A step that waits for the person has not begun. One of another chat is forgotten. */
    follow(items: readonly { id: string; state: ActivityState }[], waiting: ReadonlySet<string>, now: number) {
      const counting = new Set<string>();
      for (const { id, state } of items) {
        if (state === "running" && !waiting.has(id)) {
          counting.add(id);
          if (!startedAt.has(id)) startedAt.set(id, now);
        } else if (state !== "running" && startedAt.has(id)) took.set(id, seconds(id, now));
      }
      for (const id of startedAt.keys()) if (!counting.has(id)) startedAt.delete(id);
    },
  };
}

/** How an answer stands. Only an error is a failure: every other early end is a stop. */
export function answerState(
  message: { status?: { type: string; reason?: string } },
  running: boolean,
): ActivityState {
  if (running) return "running";
  if (message.status?.type !== "incomplete") return "done";
  return message.status.reason === "error" ? "failed" : "stopped";
}

export type ActivityTranslate = (
  key: string,
  values?: Record<string, string | number>,
) => string;

type Line = Pick<
  ToolActivity,
  "kind" | "subject" | "path" | "action" | "files" | "delta" | "state"
> & { tool?: string };

const NEEDS_SUBJECT: ReadonlySet<ActivityKind> = new Set([
  "ask",
  "search",
  "read",
  "browse",
  "edit",
  "create",
  "terminal",
  "image",
  "video",
  "look",
  "file",
  "docs",
  "research",
  "skill",
  "forget",
]);

function failure(item: Line, tr: ActivityTranslate): string {
  const subject = item.subject;
  const ran = item.action === "refused" ? "start" : "run";
  switch (item.kind) {
    case "read":
    case "browse":
    case "look":
    case "file":
    case "list":
      return tr("failed.open", { subject });
    case "search":
    case "find":
    case "docs":
      return tr("failed.search", { subject });
    case "edit":
    case "create":
      return tr("failed.edit", { subject });
    case "python":
      return tr(`failed.${ran}`, { subject: "Python" });
    case "terminal":
      return tr(`failed.${ran}`, { subject: subject || tr("aCommand") });
    case "image":
      return tr("failed.make", { subject: tr("anImage") });
    case "video":
      return tr("failed.make", { subject: tr("aVideo") });
    case "canvas":
      return tr("failed.make", { subject: subject || tr("aCanvas") });
    case "research":
      return tr("failed.research", { subject });
    case "browser":
      return tr("failed.browser");
    case "remember":
    case "forget":
      return tr("failed.memory");
    case "background":
      return tr("failed.background");
    case "console":
      return tr("failed.console");
    default:
      return tr("failed.generic", { subject: subject || item.kind });
  }
}

function sentence(item: Line, tr: ActivityTranslate): string {
  const { kind, subject, action, state } = item;
  if (state === "failed") return failure(item, tr);
  if (!subject && NEEDS_SUBJECT.has(kind)) {
    if (state === "running") return tr(`starting.${kind === "create" ? "edit" : kind}`);
    if (item.tool) return tr("tool.done", { subject: humanToolName(item.tool) });
  }
  if (state === "running") {
    if (kind === "python" && action === "chart") return tr("python.chart");
    return tr(`${kind}.running`, { subject });
  }
  if (kind === "browser") return tr(`browser.${action ?? "done"}`);
  if (kind === "background") return tr(`background.${action ?? "done"}`);
  return tr(`${kind}.done`, { subject });
}

/** A step that ran and failed: "Ran npm test" and "Failed" beside it. The others say in words that they couldn't. */
export const ranAndFailed = ({ kind, state, action }: Line): boolean =>
  state === "failed" && action !== "refused" && (kind === "terminal" || kind === "python" || kind === "tool");

function deltaText(delta: [number, number] | undefined): string {
  const counts = delta
    ? [delta[0] && `+${delta[0]}`, delta[1] && `−${delta[1]}`].filter(Boolean)
    : [];
  return counts.length ? ` (${counts.join(" ")})` : "";
}

export function describeActivity(item: Line, tr: ActivityTranslate): string {
  let text = sentence(item, tr);
  if (item.state === "stopped") return `${text} · ${tr("stopped")}`;
  if (item.state !== "done") return text;
  text += deltaText(item.delta);
  // What a script left behind says more than that one ran.
  if (item.kind === "python" && item.files?.length) {
    return item.files.length > 2
      ? tr("create.group", { count: item.files.length })
      : tr("create.done", { subject: item.files.join(", ") });
  }
  if (item.kind === "canvas" && item.subject) text += ` · ${item.subject}`;
  if (item.files?.length)
    text += ` · ${tr("made", { files: item.files.join(", ") })}`;
  return text;
}

export function researchState(status: string): ActivityState {
  if (status === "completed") return "done";
  if (status === "cancelled") return "stopped";
  return status === "failed" ? "failed" : "running";
}

export function withoutResearchCall<
  T extends Pick<ToolActivity, "kind" | "state" | "messageId">,
>(items: readonly T[], runMessageId: string | null | undefined): T[] {
  return items.filter(
    (item) =>
      item.kind !== "research" ||
      item.state !== "done" ||
      item.messageId !== runMessageId,
  );
}

export type ActivityGroup<T> = { id: string; items: T[] };

function groupKey(item: Line): string | null {
  if (item.state !== "done") return null;
  return item.kind === "tool" ? `tool:${item.subject}` : item.kind;
}

export function groupActivity<T extends Line & { id: string }>(
  items: readonly T[],
): ActivityGroup<T>[] {
  const groups: ActivityGroup<T>[] = [];
  for (const item of items) {
    const key = groupKey(item);
    const last = groups.at(-1);
    if (key && last && groupKey(last.items[0] as T) === key) {
      last.items.push(item);
      last.id = item.id;
    } else groups.push({ id: item.id, items: [item] });
  }
  return groups;
}

export const sameGroups = <T>(a: readonly ActivityGroup<T>[], b: readonly ActivityGroup<T>[]): boolean =>
  a.length === b.length &&
  a.every(({ items }, at) => {
    const next = b[at]?.items ?? [];
    return items.length === next.length && items.every((item, index) => item === next[index]);
  });

/** Newest first, but counted from the oldest: a new row changes only the first chunk. */
export function chunkFromOldest<T>(items: readonly T[], size: number): T[][] {
  const first = items.length % size;
  const chunks = first ? [items.slice(0, first)] : [];
  for (let at = first; at < items.length; at += size) chunks.push(items.slice(at, at + size));
  return chunks;
}

const MAX_SUBJECTS = 3;

function subjectsOf(items: readonly Line[]): string[] {
  const seen = new Set<string>();
  for (const item of items) {
    if (item.kind === "tool") continue;
    const names = item.kind === "python" ? (item.files ?? []) : [item.subject];
    for (const name of names) if (name) seen.add(name);
  }
  return [...seen];
}

export function describeGroup(
  items: readonly Line[],
  tr: ActivityTranslate,
  locale = "en",
): string {
  const first = items[0];
  if (!first) return "";
  if (items.length === 1) return describeActivity(first, tr);
  const edits = first.kind === "edit" || first.kind === "create";
  const counts = edits
    ? deltaText([
        items.reduce((sum, item) => sum + (item.delta?.[0] ?? 0), 0),
        items.reduce((sum, item) => sum + (item.delta?.[1] ?? 0), 0),
      ])
    : "";
  const head = `${groupHead(items, tr)}${counts}`;
  const subjects = subjectsOf(items);
  if (!subjects.length || (edits && new Set(items.map((item) => item.path ?? item.subject)).size === 1)) return head;
  const shown = subjects.slice(0, MAX_SUBJECTS);
  if (subjects.length > MAX_SUBJECTS)
    shown.push(tr("more", { count: subjects.length - MAX_SUBJECTS }));
  let list: string;
  try {
    list = new Intl.ListFormat(locale, { type: "conjunction" }).format(shown);
  } catch {
    list = shown.join(", ");
  }
  return `${head} · ${list}`;
}

export type RunInWords = { text: string; failed: number; delta: [number, number] };

/** A run of calls in one line: each kind once, in the order they first came. */
export function describeRun(items: readonly Line[], tr: ActivityTranslate): RunInWords {
  const kinds = new Map<string, Line[]>();
  const delta: [number, number] = [0, 0];
  for (const item of items) {
    const key = item.kind === "tool" ? `tool:${item.subject}` : item.kind;
    const same = kinds.get(key);
    if (same) same.push(item);
    else kinds.set(key, [item]);
    if (item.state !== "done") continue;
    delta[0] += item.delta?.[0] ?? 0;
    delta[1] += item.delta?.[1] ?? 0;
  }
  let failed = 0;
  const text = [...kinds.values()].map((same) => {
    const first = same[0] as Line;
    // On its own it says itself what went wrong.
    if (same.length === 1) return describeActivity({ ...first, delta: undefined, files: undefined }, tr);
    failed += same.filter((item) => item.state === "failed").length;
    const worked = same.filter((item) => item.state !== "failed" && item.state !== "stopped");
    if (worked.length > 0) return groupHead(worked, tr);
    return same.every((item) => item.state === "stopped") ? `${groupHead(same, tr)} · ${tr("stopped")}` : groupHead(same, tr);
  });
  return { text: text.join(" · "), failed, delta };
}

/** Several calls of one kind, counted; the same file edited twice is one file. */
function groupHead(items: readonly Line[], tr: ActivityTranslate): string {
  const { kind, subject } = items[0] as Line;
  const count =
    kind === "edit" || kind === "create"
      ? new Set(items.map((item) => item.path ?? item.subject)).size
      : items.length;
  return count === 1 ? tr(`${kind}.done`, { subject }) : tr(`${kind}.group`, { count, subject });
}

export type ToolDetail = {
  input: { text: string; language: string } | null;
  output: string;
};

const MAX_DETAIL_CHARS = 20_000;
// biome-ignore lint/suspicious/noControlCharactersInRegex: terminal colour codes start with ESC.
const ANSI = /\u001b\[[0-9;?]*[ -/]*[@-~]/g;

function detailText(text: string): string {
  const plain = text.replace(ANSI, "").replace(/\r\n?/g, "\n").trim();
  return plain.length > MAX_DETAIL_CHARS
    ? `${plain.slice(0, MAX_DETAIL_CHARS)}\n…`
    : plain;
}

export function toolDetail(raw: unknown): ToolDetail | null {
  const part = raw as PartLike | null;
  if (part?.type !== "tool-call" || typeof part.toolName !== "string")
    return null;
  const args = (
    part.args && typeof part.args === "object" ? part.args : {}
  ) as Args;
  const command = str(args, "command");
  const code = str(args, "code");
  const input = command
    ? { text: detailText(command), language: "bash" }
    : code
      ? { text: detailText(code), language: "python" }
      : Object.keys(args).length
        ? {
            text: detailText(JSON.stringify(args, null, 2)),
            language: "json",
          }
        : null;
  return { input, output: detailText(resultText(part.result)) };
}
