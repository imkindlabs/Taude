// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { BleepPlayer } from "@/assets/bleep";
import { hushPose } from "./hush-pose";

/** Plays "his lips are sealed" with the mascot's own brush. Paused time does not count. */
export function mountHush(canvas: HTMLCanvasElement): Pick<BleepPlayer, "start" | "stop"> | null {
  const bleep = window.Bleep;
  const context = canvas.getContext("2d");
  if (!bleep || !context) return null;
  let frame = 0;
  let shown = 0;
  let last: number | null = null;

  const draw = (now: number) => {
    // A long gap is a hidden window or a busy one, not a part of the act.
    if (last !== null) shown += Math.min(now - last, 100) / 1000;
    last = now;
    const scale = Math.min(window.devicePixelRatio || 1, 3);
    const width = Math.round(canvas.clientWidth * scale);
    const height = Math.round(canvas.clientHeight * scale);
    if (width > 0 && height > 0) {
      if (canvas.width !== width || canvas.height !== height) {
        canvas.width = width;
        canvas.height = height;
      }
      bleep.draw(context, width, height, hushPose(shown, bleep.rest()), "tight");
    }
    frame = requestAnimationFrame(draw);
  };

  return {
    start() {
      if (frame === 0) frame = requestAnimationFrame(draw);
    },
    stop() {
      cancelAnimationFrame(frame);
      frame = 0;
      last = null;
    },
  };
}
