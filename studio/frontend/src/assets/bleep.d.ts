// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

// bleep.js is the mascot pack's player, unchanged: it sets window.Bleep when imported.
export interface BleepPlayer {
  readonly state: string;
  speed: number;
  play(state: string, options?: { then?: string }): void;
  progress(value: number): void;
  look(x: number | null, y?: number): void;
  start(): void;
  stop(): void;
}

/** How he stands at one moment; the player has more fields than are named here. */
export interface BleepPose {
  st: number;
  sx: number;
  sy: number;
  hair: number[];
  face: { k: string; x?: number; y?: number; l?: number; r?: number };
  mouth: { k: string; x?: number };
  /** The BLEEP bar over his mouth, as an offset from where it sits. */
  gag?: number;
  hl: [number, number, number];
  hr: [number, number, number];
  [other: string]: unknown;
}

declare global {
  interface Window {
    Bleep?: {
      mount(
        canvas: HTMLCanvasElement,
        options?: { state?: string; view?: "tight" | [number, number, number] },
      ): BleepPlayer;
      states: string[];
      rest(): BleepPose;
      draw(
        context: CanvasRenderingContext2D,
        width: number,
        height: number,
        pose: BleepPose,
        view?: "tight" | [number, number, number],
      ): void;
    };
  }
}
