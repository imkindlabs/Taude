// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { flushSync } from "react-dom";

/** The line that stands for the steps of a long answer that are not on the page (answer-parts.tsx). */
export const EARLIER_STEPS_SLOT = "earlier-steps";
/** Sent to that line: put the step with this index on the page. */
export const SHOW_STEP_EVENT = "taude:show-step";

/** Before a jump to a step looks for it. The step is there when this returns. */
export function showEarlierStep(message: Element, part: number): void {
  const line = message.querySelector<HTMLElement>(`[data-slot="${EARLIER_STEPS_SLOT}"]`);
  // The Focus view hides the line along with the steps: the jump ends at its own line then.
  if (!line || line.getClientRects().length === 0 || part > Number(line.dataset.chatPartEnd)) return;
  line.dispatchEvent(new CustomEvent<number>(SHOW_STEP_EVENT, { detail: part }));
}

const FIND_FLAG = "data-find-bar-open";
const waiting = new Set<() => void>();
let printing = false;
let stop: (() => void) | null = null;

/** Find and paper take what is on the page, so while they are at it an answer is there as a whole. */
export const wholeAnswersWanted = (): boolean =>
  printing || document.documentElement.hasAttribute(FIND_FLAG);

export function onWholeAnswersWanted(changed: () => void): () => void {
  waiting.add(changed);
  stop ??= watch();
  return () => {
    waiting.delete(changed);
    if (waiting.size > 0) return;
    stop?.();
    stop = null;
  };
}

function watch(): () => void {
  const tell = () => {
    for (const changed of [...waiting]) changed();
  };
  const print = (now: boolean) => () => {
    printing = now;
    // The page is taken right after this event.
    flushSync(tell);
  };
  const before = print(true);
  const after = print(false);
  const flags = new MutationObserver(tell);
  flags.observe(document.documentElement, { attributes: true, attributeFilter: [FIND_FLAG] });
  window.addEventListener("beforeprint", before);
  window.addEventListener("afterprint", after);
  return () => {
    printing = false;
    flags.disconnect();
    window.removeEventListener("beforeprint", before);
    window.removeEventListener("afterprint", after);
  };
}
