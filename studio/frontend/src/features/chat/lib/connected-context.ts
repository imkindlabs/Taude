// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export type ConnectedSegment = "system" | "tools" | "mcp" | "memory" | "messages";

/** Splits a reported total into its parts. They always add up to exactly `used`: what the fixed parts
 *  do not explain is the conversation, and a chat that was just compacted never shows more than it holds. */
export function connectedSegments(
  parts: { system: number; memory: number; tools: number; mcp: number },
  used: number,
): { key: ConnectedSegment; tokens: number }[] {
  let left = used;
  const take = (tokens: number) => {
    const taken = Math.min(left, Math.max(0, tokens));
    left -= taken;
    return taken;
  };
  const fixed = (["system", "tools", "mcp", "memory"] as const).map((key) => ({ key, tokens: take(parts[key]) }));
  return [...fixed.filter(({ tokens }) => tokens > 0), { key: "messages" as const, tokens: left }];
}
