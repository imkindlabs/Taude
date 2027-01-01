// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// Relative with .ts: the node tests import this file and cannot resolve @/.
import { ASPECT_RATIOS } from "../../../components/aspect-ratios.ts";

// Models round sides to their own multiple, so 1344 by 752 is what "16:9" comes out as.
const SAME_SHAPE = 0.035;

/** The common ratio these sides are, long side first, or null. */
export function ratioKey(width: number, height: number): string | null {
  const ratio = Math.max(width, height) / Math.min(width, height);
  for (const [key, [long, short]] of Object.entries(ASPECT_RATIOS)) {
    if (Math.abs(ratio / (long / short) - 1) <= SAME_SHAPE) return key;
  }
  return null;
}

/** "16:9", "9:16", or the size itself when it is no common ratio. */
export function ratioName(width: number, height: number): string {
  const key = ratioKey(width, height);
  if (!key) return `${width} × ${height}`;
  return height > width ? key.split(":").reverse().join(":") : key;
}
