// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import * as React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import * as jsxRuntime from "react/jsx-runtime";

import * as toolText from "../src/components/assistant-ui/tool-arg-text.ts";
import * as activity from "../src/features/chat/lib/activity.ts";
import * as terminalTool from "../src/features/chat/lib/terminal-tool.ts";
import * as mcpNames from "../src/features/chat/utils/mcp-tool-name.ts";
import * as htmlFences from "../src/features/chat/artifacts/html-fences.ts";
import { en } from "../src/i18n/locales/en.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

const cards = new URL("../src/components/assistant-ui/", import.meta.url);
let part: Record<string, unknown>;
let waiting = false;
const t = (key: string, values: Record<string, unknown> = {}) => {
  const text = key.split(".").reduce<unknown>((node, name) => (node as Record<string, unknown>)[name], en) as string;
  return text.replace(/\{(\w+)\}/g, (_, name: string) => String(values[name] ?? ""));
};
const { ToolFallbackTrigger } = loadWithStubs<
  typeof import("../src/components/assistant-ui/tool-fallback.tsx")
>(new URL("tool-fallback.tsx", cards), {
  react: React,
  "react/jsx-runtime": jsxRuntime,
  "@assistant-ui/react": {
    useAuiState: (select: (s: { part: unknown }) => unknown) => select({ part }),
  },
  "./tool-arg-text": toolText,
  "@/features/chat/utils/mcp-tool-name": mcpNames,
  "@/components/ui/unmeasured-collapsible": { UnmeasuredCollapsibleTrigger: "button" },
  "@/lib/utils": { cn: () => "" },
  "@hugeicons/react": { HugeiconsIcon: () => null },
  "@hugeicons/core-free-icons": {},
  "lucide-react": {},
  "@/lib/chevron-icons": {},
  "@/components/ui/button": {},
  "@/components/ui/spinner": { Spinner: () => null },
  "@/features/chat/stores/chat-preferences-store": {},
  "@/components/assistant-ui/use-intent-aware-autoscroll": {},
  "@/hooks/use-collapse-scroll-lock": {},
  "@/features/chat/mcp-apps/mcp-app-frame": {},
  "@/features/chat/mcp-apps/mcp-ui": {},
  "@/features/chat/mcp-sign-in-required": {},
  "@/features/connectors": {},
  "@/features/settings": {},
  "@/i18n": { useT: () => t },
  "@/features/chat/lib/activity": activity,
  "@/features/chat/lib/chat-edits": {},
  "@/features/chat/lib/terminal-tool": terminalTool,
  "@/i18n/en/surfaces": {},
  "@/components/assistant-ui/sandbox-files": {},
  "@/components/assistant-ui/sandbox-files-view": {},
  "@/components/line-counts": { LineCounts: ({ added, removed }: { added: number; removed: number }) => ` (+${added} −${removed})` },
  "@/components/assistant-ui/tool-change": {},
  "@/components/assistant-ui/tool-pictures": {},
  "@/features/chat/chat-project-scope": {},
  "@/features/chat/tool-approval": { useToolAwaitingApproval: () => waiting },
  "@/lib/strip-ansi": {},
  "@/features/computer-use/summary": {},
  "@/lib/internet-icon": {},
  "@/lib/wrench-icon": {},
  "./tool-activity-open-state": {},
});

const header = (toolName: string, props: object = {}) => renderToStaticMarkup(
  React.createElement(ToolFallbackTrigger, { toolName, status: { type: "complete" }, ...props }),
).replace(/<[^>]+>/g, "");

test("named card headers read the decision from their own part, including on reload", () => {
  for (const status of [{ type: "complete" } as const, undefined]) {
    for (const toolName of ["python", "terminal", "web_search", "mcp__server__read"]) {
      part = { type: "tool-call", toolName, provenance: { approval_outcome: "denied" } };
      assert.match(header(toolName, { status }), /^Not allowed: /, toolName);
      part = { type: "tool-call", toolName, result: "The user declined to run this tool call." };
      assert.match(header(toolName, { status }), /^(Used|Ran) /, toolName);
    }
  }
});

test("a search that never ran does not claim it searched", () => {
  const args = { query: "cats" };
  const search = () => header('Searched "cats"', { unapprovedName: "Web search · cats" });
  for (const outcome of ["denied", "expired", "unattended", "cancelled"] as const) {
    part = { type: "tool-call", toolName: "web_search", args, provenance: { approval_outcome: outcome } };
    assert.equal(search(), `${en.chatExtras.toolOutcome[outcome]}: Web search · cats`);
  }
  for (const provenance of [undefined, { approval_outcome: "answered" }]) {
    part = { type: "tool-call", toolName: "web_search", args, result: "ok", provenance };
    assert.equal(search(), "Searched the web for cats");
  }
});

test("a step says what it did to what, and while it waits for a yes only what it would touch", () => {
  const edits = [{ old_string: "a", new_string: "b" }];
  part = { type: "tool-call", toolCallId: "e", toolName: "edit_file", args: { path: "src/cart.py", edits } };
  assert.equal(header("edit_file", { status: { type: "running" } }), "Editing cart.py…".repeat(2));
  waiting = true;
  assert.equal(header("edit_file", { status: { type: "running" } }), "Edit cart.py?".repeat(2));
  part = { ...part, toolName: "python", args: { code: "from docx import Document" } };
  assert.equal(header("Python: from docx", { status: { type: "running" } }), "Run Python?".repeat(2));
  part = { ...part, toolName: "edit_file", args: { path: "src/cart.py", edits } };
  waiting = false;
  part = { ...part, result: "Edited" };
  assert.equal(header("edit_file"), "Edited cart.py (+1 −1)");
  part = { ...part, provenance: { approval_outcome: "denied" } };
  assert.equal(header("edit_file"), "Not allowed: cart.py");
});

const { RenderHtmlToolUI } = loadWithStubs<
  typeof import("../src/components/assistant-ui/tool-ui-render-html.tsx")
>(new URL("tool-ui-render-html.tsx", cards), {
  react: React,
  "react/jsx-runtime": jsxRuntime,
  "@assistant-ui/react": {
    useAuiState: (select: (s: unknown) => unknown) =>
      select({
        part,
        message: { status: { type: "complete" }, createdAt: new Date() },
        thread: { isRunning: false },
      }),
    useToolArgsStatus: () => ({ propStatus: {} }),
  },
  "./tool-arg-text": toolText,
  "@/i18n": { useT: () => t },
  "@/i18n/en/surfaces": {},
  "@/features/chat": {
    ArtifactCard: () => "ARTIFACT-CARD",
    isHeldRenderHtmlToolPart: htmlFences.isHeldRenderHtmlToolPart,
  },
  "@/lib/app-session-start": { appSessionStartedAt: () => 0 },
  "@hugeicons/react": { HugeiconsIcon: () => null },
  "@hugeicons/core-free-icons": {},
});

test("an HTML canvas the user did not allow is never rendered", () => {
  const card = () => renderToStaticMarkup(
    React.createElement(RenderHtmlToolUI, {
      args: { code: "<script>fetch('https://example.com')</script>", title: "Demo" },
      result: "The user declined to run this tool call.",
      status: { type: "complete" },
      toolCallId: "call-1",
    } as never),
  );
  for (const [outcome, label] of Object.entries(en.chatExtras.toolOutcome).slice(0, 4)) {
    part = { type: "tool-call", toolName: "render_html", provenance: { approval_outcome: outcome } };
    assert.doesNotMatch(card(), /ARTIFACT-CARD/, outcome);
    assert.match(card(), new RegExp(`${label}: HTML preview`), outcome);
  }
  part = { type: "tool-call", toolName: "render_html" };
  assert.match(card(), /ARTIFACT-CARD/);
});

test("a gated canvas stopped before its answer stays closed; an approved one renders", () => {
  const card = (status: unknown, result?: string) => renderToStaticMarkup(
    React.createElement(RenderHtmlToolUI, {
      args: { code: "<script>fetch('https://example.com')</script>", title: "Demo" },
      result,
      status,
      toolCallId: "call-1",
    } as never),
  );
  part = { type: "tool-call", toolName: "render_html", toolApprovalId: "ap-1" };
  const stopped = card({ type: "incomplete", reason: "cancelled" });
  assert.doesNotMatch(stopped, /ARTIFACT-CARD/);
  assert.match(stopped, /Cancelled: HTML preview/);
  for (const result of ["Rendered HTML canvas: Demo.", "(output omitted: 182 chars, no context room left)"]) {
    part = { type: "tool-call", toolName: "render_html", toolApprovalId: "ap-1", result };
    assert.match(card({ type: "complete" }, result), /ARTIFACT-CARD/, result);
  }
});
