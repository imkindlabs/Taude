// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { ActivityTranslate } from "../lib/activity.ts";

/** Mirrors NUDGE_TOOL_CALLS_STATUS in backend core/inference/tool_call_parser.py; keep in sync. */
export const NUDGE_TOOL_CALLS_STATUS = "Nudging tool calls";

export type ToolStatusKind =
  | "nudge"
  | "approval"
  | "terminal"
  | "web"
  | "computer"
  | "image"
  | "video"
  | "tool"
  | "queue";

const CALLED_TOOL = /^Calling: (?:.+ · )?([\w-]+)$/;

const PYTHON_STATUS_PREFIXES = ["Running Python:", "Running Python..."];
const COMMAND_STATUS_PREFIXES = ["Running:", "Running command..."];

const TERMINAL_STATUS_PREFIXES = [
  ...PYTHON_STATUS_PREFIXES,
  ...COMMAND_STATUS_PREFIXES,
  "Editing:",
  "Editing file...",
  "Reading your terminal",
];

const WEB_STATUS_PREFIXES = [
  "Searching:",
  "Reading:",
  "Finding images:",
  "Reading page...",
  "Reading the page",
  "Opening a page...",
  "Reloading the page",
  "Running a script on the page",
  "Reading browsing history",
  "Searching browsing history:",
  "Switching tabs",
  "Listing browser tabs",
];

const COMPUTER_STATUS_PREFIXES = [
  "Using the computer",
  "Viewing the screen",
  "Zooming in on the screen",
  "Read the pointer position",
];

export function toolStatusKind(status: string): ToolStatusKind {
  if (status === NUDGE_TOOL_CALLS_STATUS) {
    return "nudge";
  }
  if (status.startsWith("Waiting for approval:")) return "approval";
  if (status.startsWith("Waiting for ")) {
    return "queue";
  }
  if (TERMINAL_STATUS_PREFIXES.some((prefix) => status.startsWith(prefix))) {
    return "terminal";
  }
  const tool = CALLED_TOOL.exec(status)?.[1];
  if (
    tool === "generate_image" ||
    tool === "view_image" ||
    status.startsWith("Generating image:") ||
    status.startsWith("Viewing image:")
  ) {
    return "image";
  }
  if (tool === "generate_video" || status.startsWith("Generating video:")) {
    return "video";
  }
  if (
    tool === "web_search" ||
    WEB_STATUS_PREFIXES.some((prefix) => status.startsWith(prefix))
  ) {
    return "web";
  }
  if (
    tool === "computer" ||
    COMPUTER_STATUS_PREFIXES.some((prefix) => status.startsWith(prefix))
  ) {
    return "computer";
  }
  return "tool";
}

/** The server says it in English. Each of these has words of its own in every language. */
const IN_WORDS: readonly (readonly [prefix: string, named: string | null, unnamed: string])[] = [
  ["Running Python", null, "python.running"],
  ["Running:", null, "starting.terminal"],
  ["Running command", null, "starting.terminal"],
  ["Editing:", "edit.running", "starting.edit"],
  ["Editing file", null, "starting.edit"],
  ["Searching:", "search.running", "starting.search"],
  ["Reading:", "read.running", "starting.read"],
  ["Reading page", null, "starting.read"],
  ["Opening:", "browse.running", "starting.browse"],
  ["Opening a page", null, "starting.browse"],
  ["Reading your terminal", null, "console.running"],
  ["Generating image", null, "starting.image"],
  ["Generating video", null, "starting.video"],
  ["Viewing image:", "look.running", "starting.look"],
  ["Reading file: .", null, "list.running"],
  ["Reading file:", "file.running", "starting.file"],
  ["Searching files:", "find.running", "starting.file"],
];

/** What runs now, in the person's language; as the server said it where there are no words for it. */
export function toolStatusInWords(status: string, tr: ActivityTranslate): string {
  const label = toolStatusLabel(status);
  for (const [prefix, named, unnamed] of IN_WORDS) {
    if (!status.startsWith(prefix) && label !== prefix) continue;
    const subject = named ? status.slice(prefix.length).trim() : "";
    return named && subject ? tr(named, { subject: named === "look.running" || named === "file.running" ? subject.split(/[\\/]/).pop() ?? subject : subject }) : tr(unnamed);
  }
  return label;
}

export function toolStatusLabel(status: string): string {
  if (PYTHON_STATUS_PREFIXES.some((prefix) => status.startsWith(prefix))) {
    return "Running Python";
  }
  if (COMMAND_STATUS_PREFIXES.some((prefix) => status.startsWith(prefix))) {
    return "Running command";
  }
  const action = /^(Generating (?:image|video)|Typing):/.exec(status)?.[1];
  if (action) return action;

  // MCP status prefixes the server; the full status shows on hover.
  const call = CALLED_TOOL.exec(status);
  if (!call) return status.replace(/^Calling: /, "");

  const tool = call[1];
  if (tool === "generate_image") return "Generating image";
  if (tool === "generate_video") return "Generating video";

  const label = tool.replaceAll("_", " ");
  return label.charAt(0).toUpperCase() + label.slice(1);
}
