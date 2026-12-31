// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** So long without a sign of the user counts as having been away. */
export const AWAY_MS = 5 * 60_000;

interface Message {
  id: string;
  role: string;
  status?: { type: string };
  content: readonly { type: string }[];
}

/** The finished answer a reminder would be about, or null for a chat that one glance explains. */
export function answerToRecap(messages: readonly Message[]): string | null {
  const last = messages.at(-1);
  if (last?.role !== "assistant" || last.status?.type !== "complete") return null;
  if (!last.content.some((part) => part.type === "text")) return null;
  const longer = messages.filter((message) => message.role === "user").length > 1;
  return longer || last.content.some((part) => part.type === "tool-call") ? last.id : null;
}

/** How long to wait before looking again; 0 once the user has been away long enough. */
export function awayIn(seen: number, now: number): number {
  return Math.max(0, seen + AWAY_MS - now);
}
