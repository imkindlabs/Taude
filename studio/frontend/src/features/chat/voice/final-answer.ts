// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

type Part = { type: string; text?: string };
type Message = { role: string; content: string | readonly Part[] };

/** As the reader gets it: every text part of a message in one. */
export const textParts = (parts: readonly Part[]): string =>
  parts
    .filter((part) => part.type === "text")
    .map((part) => part.text ?? "")
    .join("\n\n");

/** Where the last step is, or -1. */
export const lastStep = (parts: readonly Part[]): number => parts.map((part) => part.type).lastIndexOf("tool-call");

/** What was said after the last step. The notes between the steps are folded away on screen, and not read. */
export function finalAnswer(parts: readonly Part[]): string {
  const said = textParts(parts.slice(lastStep(parts) + 1));
  return said.trim() ? said : textParts(parts);
}

/** The final answer of the message whose whole text is [spoken]; null when that is all of it. */
export function finalAnswerOf(messages: readonly Message[], spoken: string): string | null {
  const message = [...messages]
    .reverse()
    .find(({ role, content }) => role === "assistant" && typeof content !== "string" && textParts(content) === spoken);
  const said = message && typeof message.content !== "string" ? finalAnswer(message.content) : spoken;
  return said === spoken ? null : said;
}
