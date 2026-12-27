// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

type Part = { type: string; text?: string };
type Message = { role: string; content: string | readonly Part[] };

/** As the reader gets it: every text part of a message in one. */
const wholeText = (parts: readonly Part[]): string =>
  parts
    .filter((part) => part.type === "text")
    .map((part) => part.text ?? "")
    .join("\n\n");

/** What was said after the last step. The notes between the steps are folded away on screen, and not read. */
export function finalAnswer(parts: readonly Part[]): string {
  const step = parts.map((part) => part.type).lastIndexOf("tool-call");
  const said = wholeText(parts.slice(step + 1));
  return said.trim() ? said : wholeText(parts);
}

/** The final answer of the message whose whole text is [spoken]; null when that is all of it. */
export function finalAnswerOf(messages: readonly Message[], spoken: string): string | null {
  const message = [...messages]
    .reverse()
    .find(({ role, content }) => role === "assistant" && typeof content !== "string" && wholeText(content) === spoken);
  const said = message && typeof message.content !== "string" ? finalAnswer(message.content) : spoken;
  return said === spoken ? null : said;
}
