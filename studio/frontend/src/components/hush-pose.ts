// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { BleepPose } from "@/assets/bleep";

/** How long he takes to keep quiet; afterwards he only breathes, blinks and glances around. */
export const HUSH_SECONDS = 3.4;
export const HUSH_REST_SECONDS = 5;

const mix = (from: number, to: number, k: number): number => from + (to - from) * k;
const smooth = (k: number): number => k * k * (3 - 2 * k);

/** Value at `t` along [time, value] points; holds before the first and after the last. */
export function along(t: number, points: readonly (readonly [number, number])[]): number {
  let [t0, v0] = points[0];
  if (t <= t0) return v0;
  for (const [t1, v1] of points) {
    if (t < t1) return mix(v0, v1, smooth((t - t0) / (t1 - t0)));
    [t0, v0] = [t1, v1];
  }
  return v0;
}

/** A blink is a quick close and open around `at`. */
const blink = (t: number, at: number): number =>
  along(t, [
    [at, 0],
    [at + 0.06, 1],
    [at + 0.1, 1],
    [at + 0.17, 0],
  ]);

/**
 * He looks left, looks right, a BLEEP bar drops over his mouth, and he winks: his lips are sealed.
 * `rest` is his own resting pose from the player, so that he stays the same character.
 */
export function hushPose(t: number, rest: BleepPose): BleepPose {
  const breath = 0.2 + 0.2 * Math.sin(t * 2.4);
  const later = t > HUSH_SECONDS ? (t - HUSH_SECONDS) % HUSH_REST_SECONDS : 0;
  const landed = Math.max(0, t - 1.95);
  const hit = t > 1.95 ? Math.exp(-7 * landed) * Math.cos(20 * landed) : 0;
  const wink = along(t, [
    [2.55, 0],
    [2.65, 1],
    [3.0, 1],
    [3.1, 0],
  ]);
  const looking = along(t, [
    [0.35, 0],
    [0.47, -1.5],
    [0.95, -1.5],
    [1.1, 1.5],
    [1.6, 1.5],
    [1.72, 0],
  ]);
  const glance = along(later, [
    [2.4, 0],
    [2.52, -1.4],
    [3.1, -1.4],
    [3.22, 1.4],
    [3.8, 1.4],
    [3.92, 0],
  ]);
  const shut = Math.max(blink(t, 1.68), blink(later, 1.2), blink(later, 4.2));
  const wary = t < 1.72 ? 0.35 : 0.5;
  const holding = along(t, [
    [1.98, 0],
    [2.12, 1],
    [3.1, 1],
    [3.35, 0],
  ]);
  return {
    ...rest,
    st: breath - 1.1 * hit,
    sx: 1 + 0.12 * hit,
    sy: 1 - 0.13 * hit,
    hair: rest.hair.map((h, i) => Math.max(0.4, h - 1.6 * hit * (1 + 0.2 * i))),
    face: {
      k: "eyes",
      x: looking + glance,
      y: 0,
      l: Math.max(shut, wary * (1 - wink)),
      r: Math.max(shut, wink, t < 1.72 ? 0.35 : 0),
    },
    mouth: t < 1.8 ? { k: "line", x: (looking + glance) * 0.4 } : { k: "line" },
    // The bar comes from above the picture and bounces once.
    gag:
      t < 1.75
        ? undefined
        : t < 1.95
          ? mix(-15, 0, ((t - 1.75) / 0.2) ** 2)
          : -1.6 * Math.max(0, Math.sin(Math.min(Math.PI, landed * 18))) * Math.exp(-3 * landed),
    hl: [mix(-7.5, -5.9, holding), mix(-4, -2.9, holding) + 0.3 * Math.sin(t * 2.4 - 0.9), 1],
    hr: [mix(7.5, 5.9, holding), mix(-4, -2.9, holding) + 0.3 * Math.sin(t * 2.4 - 1.3), 1],
  };
}
