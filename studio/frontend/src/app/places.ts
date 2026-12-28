// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { RouterHistory } from "@tanstack/react-router";
import { useSyncExternalStore } from "react";

const INDEX = "__TSR_index";
/** Kept for a reload, which keeps the places ahead as well. */
const LAST_KEY = "bleep:places-last";

type Steps = { back: boolean; forward: boolean };

let history: RouterHistory | null = null;
let last = 0;
let steps: Steps = { back: false, forward: false };
const listeners = new Set<() => void>();

const blankChat = (path: string, search: URLSearchParams): boolean =>
  path === "/chat" && [...search.keys()].every((key) => key === "new" || key === "project") && (search.has("new") || !search.size);

/** Whether going to `to` stays where the user already is, so Back would only seem to do nothing. */
export function samePlace(from: string, to: string): boolean {
  const a = new URL(from, "http://app");
  const b = new URL(to, "http://app");
  if (a.pathname !== b.pathname) return false;
  // One empty chat after another: what was typed is carried along.
  if (blankChat(a.pathname, a.searchParams) && blankChat(b.pathname, b.searchParams)) {
    return a.searchParams.get("project") === b.searchParams.get("project");
  }
  // The menu entry of the page that is open.
  return b.pathname !== "/chat" && !b.searchParams.size && !b.hash;
}

function indexNow(): number {
  return (history?.location.state as Record<string, number | undefined> | undefined)?.[INDEX] ?? 0;
}

function update(): void {
  const index = indexNow();
  const next = { back: index > 0, forward: index < last };
  if (next.back === steps.back && next.forward === steps.forward) return;
  steps = next;
  for (const listener of listeners) listener();
}

/** Makes the history skip steps that lead nowhere new, and knows whether there is a way back or forward. */
export function trackPlaces(create: () => RouterHistory): RouterHistory {
  // Read before the history is made, which numbers a fresh page 0: only a reload has places ahead.
  const reloaded = typeof window.history.state?.[INDEX] === "number";
  const source = create();
  history = source;
  const { push, replace } = source;
  source.push = (path, state, options) =>
    (samePlace(source.location.href, path) ? replace : push)(path, state, options);
  last = Math.max(indexNow(), (reloaded && Number(sessionStorage.getItem(LAST_KEY))) || 0);
  source.subscribe(({ action }) => {
    if (action.type === "PUSH") {
      last = indexNow();
      sessionStorage.setItem(LAST_KEY, String(last));
    }
    update();
  });
  update();
  return source;
}

/** Whether Back and Forward lead anywhere. */
export function useSteps(): Steps {
  return useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => steps,
  );
}

export const goBack = (): void => {
  if (steps.back) window.history.back();
};
export const goForward = (): void => {
  if (steps.forward) window.history.forward();
};
