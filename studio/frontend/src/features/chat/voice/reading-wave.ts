// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** The line of bars that shows a reading: how loud each moment is, and how far it has come. */

import type { ReadingView } from "./reading-session.ts";

/** A moment that isn't made yet is a low dot of this height. */
const DOT = 0.1;

/** The height of each of `count` bars, 0 to 1. */
export function barsOf(view: Pick<ReadingView, "pieces" | "rest">, count: number): number[] {
  const total = lengthOf(view);
  const bars = new Array<number>(count).fill(DOT);
  let start = 0;
  for (const { seconds, wave } of view.pieces) {
    if (wave && wave.length > 0 && seconds > 0) {
      const first = Math.ceil((start / total) * count - 0.5);
      for (let bar = Math.max(0, first); bar < count; bar++) {
        const from = ((bar / count) * total - start) / seconds;
        if (from >= 1) break;
        const to = (((bar + 1) / count) * total - start) / seconds;
        const end = Math.min(wave.length, Math.max(1, Math.ceil(to * wave.length)));
        const part = wave.slice(Math.max(0, Math.floor(from * wave.length)), end);
        bars[bar] = Math.max(DOT, part.reduce((sum, loud) => sum + loud, 0) / Math.max(1, part.length));
      }
    }
    start += seconds;
  }
  return bars;
}

/** All of it in seconds, as far as it is written. */
export function lengthOf(view: Pick<ReadingView, "pieces" | "rest">): number {
  return Math.max(0.1, view.pieces.reduce((sum, piece) => sum + piece.seconds, view.rest));
}

export function clock(seconds: number): string {
  const whole = Math.max(0, Math.floor(seconds));
  const minutes = Math.floor(whole / 60) % 60;
  const hours = Math.floor(whole / 3600);
  const end = String(whole % 60).padStart(2, "0");
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, "0")}:${end}` : `${minutes}:${end}`;
}
