// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { memoOnArray } from "./message-derived.ts";

type ToolPart = {
  type: string;
  toolName?: string;
  args?: { scope?: unknown; value?: unknown };
  result?: unknown;
};

export interface MemoryChanges {
  saved: string[];
  forgotten: boolean;
  project: boolean;
}

/** What an answer really wrote to memory or took out of it; null when it left it alone. */
export const memoryChanges = memoOnArray((parts: readonly ToolPart[]): MemoryChanges | null => {
  const done = parts.filter(
    (part) =>
      part.type === "tool-call" &&
      part.toolName === "update_memory" &&
      typeof part.result === "string" &&
      part.result.startsWith("Memory updated:"),
  );
  if (done.length === 0) return null;
  return {
    saved: done.flatMap(({ args }) => (typeof args?.value === "string" ? [args.value] : [])),
    forgotten: done.some(({ args }) => args?.value === null),
    project: done.some(({ args }) => args?.scope === "project"),
  };
});
