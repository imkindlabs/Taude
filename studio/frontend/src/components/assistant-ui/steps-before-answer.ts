// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { chatToolActivity } from "../../features/chat/lib/activity.ts";

type Message = { id: string; content: readonly { type: string; text?: unknown }[] };

export type StepsBeforeAnswer = {
  /** Steps before the answer, counted as the side panel's Steps does. */
  steps: number;
  failed: number;
  /** The part that is the answer: the last text. */
  answerAt: number;
};

/** What the Focus view folds into one line; null when there is no work, or nothing said after it. */
export function stepsBeforeAnswer(message: Message): StepsBeforeAnswer | null {
  const parts = message.content;
  let answerAt = parts.length - 1;
  while (answerAt > 0 && !(parts[answerAt].type === "text" && String(parts[answerAt].text ?? "").trim())) answerAt--;
  if (answerAt <= 0) return null;
  const steps = chatToolActivity([message]).filter((step) => step.part < answerAt);
  if (steps.length === 0) return null;
  return { steps: steps.length, failed: steps.filter((step) => step.state === "failed").length, answerAt };
}
