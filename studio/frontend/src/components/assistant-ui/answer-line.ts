// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** A press this soon after a question appears was meant for something else. */
export const ANSWER_SETTLE_MS = 600;

interface Waiting {
  token: string;
  /** The chat on the page, or one side chat: each has its own first question. */
  group: string;
}

let waiting: readonly Waiting[] = [];
const listeners = new Set<() => void>();

function change(next: readonly Waiting[]): void {
  waiting = next;
  for (const listener of listeners) listener();
}

/** Lines a question up. Returns how to take it out again. */
export function lineUp(token: string, group: string): () => void {
  change([...waiting, { token, group }]);
  return () => change(waiting.filter((one) => one.token !== token));
}

export function isFirstInLine(token: string, group: string): boolean {
  return waiting.find((one) => one.group === group)?.token === token;
}

export function onLineChange(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** Whether a question's middle is in view: nobody should answer one they can't see. */
export function isOnScreen(
  box: { top: number; bottom: number },
  view: { top: number; bottom: number },
): boolean {
  const middle = (box.top + box.bottom) / 2;
  return middle >= view.top && middle <= view.bottom;
}
