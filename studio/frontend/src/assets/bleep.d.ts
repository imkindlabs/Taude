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

declare global {
  interface Window {
    Bleep?: {
      mount(
        canvas: HTMLCanvasElement,
        options?: { state?: string; view?: "tight" | [number, number, number] },
      ): BleepPlayer;
      states: string[];
    };
  }
}
