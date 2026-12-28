// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

export interface SliderRange {
  min: number;
  max: number;
  step: number;
}

/** How full the box is, from 0 to 1. */
export function fillOf(value: number, { min, max }: SliderRange): number {
  return max > min ? Math.min(1, Math.max(0, (value - min) / (max - min))) : 0;
}

/** The value a key leads to, or null when the key is not one of a slider's. */
export function keyedValue(
  key: string,
  value: number,
  { min, max, step }: SliderRange,
  big: boolean,
  mirrored: boolean,
): number | null {
  const by = step * (big ? 10 : 1);
  switch (key) {
    case "ArrowRight":
      return value + (mirrored ? -by : by);
    case "ArrowLeft":
      return value + (mirrored ? by : -by);
    case "ArrowUp":
      return value + by;
    case "ArrowDown":
      return value - by;
    case "PageUp":
      return value + step * 10;
    case "PageDown":
      return value - step * 10;
    case "Home":
      return min;
    case "End":
      return max;
    default:
      return null;
  }
}
