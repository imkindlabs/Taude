// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

export const ASK_USER_TOOL_NAME = "ask_user";
export const ASK_USER_SHOWN_PREFIX = "Asked the user:";
const MAX_OPTIONS = 4;
// Older chats saved an answer cut at this length.
const OLD_ANSWER_CHARS = 120;
const LIST_MARKER = /^\s*(?:[-*•]|\d+[.)]|[A-Da-d][.)])\s+/;
const LONE_SURROGATE =
  /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/g;

export interface AskUserChoice {
  label: string;
  /** What picking it means. */
  description?: string;
}

const tidy = (text: string) =>
  text.replace(LONE_SURROGATE, "\uFFFD").split(/\s+/).filter(Boolean).join(" ");

export const askUserOptions = (raw: unknown): string[] =>
  askUserChoices(raw).map(({ label }) => label);

export function askUserChoices(raw: unknown): AskUserChoice[] {
  let value = raw;
  if (typeof value === "string") {
    const text = value.trim();
    try {
      value = JSON.parse(text);
    } catch {
      value = text.split(/\s*(?:\n|\|)\s*/);
    }
  }
  if (!Array.isArray(value)) return [];
  const options: AskUserChoice[] = [];
  const seen = new Set<string>();
  for (let item of value) {
    let description = "";
    if (item && typeof item === "object") {
      const entry = item as Record<string, unknown>;
      item = entry.label || entry.text || entry.value || "";
      if (typeof entry.description === "string") description = tidy(entry.description);
    }
    if (typeof item !== "string" && typeof item !== "number") continue;
    const label = tidy(String(item).replace(LIST_MARKER, ""));
    const key = label.toLocaleLowerCase();
    if (label && !seen.has(key)) {
      seen.add(key);
      options.push(description ? { label, description } : { label });
    }
  }
  return options.slice(0, MAX_OPTIONS);
}

export const askUserDrafts = new WeakMap<HTMLFormElement, {
  threadId: string;
  option: string;
  draft: string;
}>();

let literalReply: (() => void) | null = null;

export function markAskUserLiteralReply(cancel: () => void): void {
  literalReply = cancel;
}

export function takeAskUserLiteralReply(): (() => void) | null {
  const literal = literalReply;
  literalReply = null;
  return literal;
}

export function askUserShown(result: unknown): boolean {
  return typeof result === "string" && result.startsWith(ASK_USER_SHOWN_PREFIX);
}

export function awaitsUserAnswer(message?: { role: string; content: unknown }): boolean {
  return message?.role === "assistant" && Array.isArray(message.content) &&
    message.content.some((part) =>
      part?.type === "tool-call" && part.toolName === ASK_USER_TOOL_NAME && askUserShown(part.result),
    );
}

export function askUserChosen(
  options: string[],
  answer: string | null,
): number {
  if (!answer) return -1;
  const said = answer.trim().split(/\s+/).join(" ").toLocaleLowerCase();
  return options.findIndex((option) => {
    const old = Array.from(option).slice(0, OLD_ANSWER_CHARS).join("").trimEnd();
    return [option, old].some((text) => text.toLocaleLowerCase() === said);
  });
}

/** Every option an answer names: those of a question that takes several stand side by side in it. */
export function askUserPicked(options: string[], answer: string | null, multiple: boolean): number[] {
  const one = askUserChosen(options, answer);
  if (one >= 0) return [one];
  if (!multiple || !answer) return [];
  let rest = tidy(answer);
  return options.flatMap((option, index) => {
    if (rest !== option && !rest.startsWith(`${option}${BETWEEN}`)) return [];
    rest = rest.slice(option.length + BETWEEN.length);
    return [index];
  });
}

const BETWEEN = ", ";
const ANSWER = "\u2192 ";

export const askUserJoined = (picked: readonly string[]): string => picked.join(BETWEEN);

export interface AskUserAnswer {
  question: string;
  answer: string;
}

/** The message a card sends: one answer stands alone, several each under their question. */
export function askUserReply(answers: readonly AskUserAnswer[]): string {
  const [only] = answers;
  if (only && answers.length === 1) return only.answer;
  return answers.map(({ question, answer }) => `${tidy(question)}\n${ANSWER}${tidy(answer)}`).join("\n\n");
}

/** The answers of a message that a card with several questions sent, or null for any other. */
export function askUserAnswers(text: string): AskUserAnswer[] | null {
  const blocks = text.trim().split("\n\n");
  if (blocks.length < 2) return null;
  const answers = blocks.map((block) => {
    const [question, answer, ...more] = block.split("\n");
    return question && answer?.startsWith(ANSWER) && more.length === 0
      ? { question, answer: answer.slice(ANSWER.length) }
      : null;
  });
  return answers.every((answer) => answer !== null) ? answers : null;
}

export function askUserSkipped(
  lastUserText: string | undefined,
  skipMessage: string,
): boolean {
  const said = (lastUserText ?? "").trim();
  return said === skipMessage || said.startsWith(`${skipMessage}\n`);
}
