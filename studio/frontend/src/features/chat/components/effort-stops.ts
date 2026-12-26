// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** The knob's left edge on a stop, over the room the knob has to move. */
export function barPosition(index: number, span: number, count: number): number {
  return count > 1 ? Math.round((index / (count - 1)) * span) : 0;
}

export function nearestStop(left: number, span: number, count: number): number {
  if (span <= 0 || count < 2) return 0;
  return Math.min(count - 1, Math.max(0, Math.round((left / span) * (count - 1))));
}

/** Null for keys the bar leaves alone. */
export function stopAfterKey(key: string, index: number, count: number): number | null {
  if (key === "ArrowLeft" || key === "ArrowDown") return Math.max(0, index - 1);
  if (key === "ArrowRight" || key === "ArrowUp") return Math.min(count - 1, index + 1);
  if (key === "Home") return 0;
  if (key === "End") return count - 1;
  return null;
}
