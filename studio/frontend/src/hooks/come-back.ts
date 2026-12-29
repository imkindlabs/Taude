// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

const PAUSES_MS = [2_000, 15_000, 60_000, 300_000];
const HELD_MS = 600_000;

/** When to start a server again that fell over. Whoever uses this computer from far away cannot press Retry, so it
 * never gives up, only gets slower. */
export class ComeBack {
  // One that has not run since the window opened starts slowly, so that its error can be read.
  private tries = 2;
  private ran = false;
  private upSince: number | null = null;

  up(now: number): void {
    if (this.upSince !== null) return;
    this.upSince = now;
    if (!this.ran) this.tries = 0;
    this.ran = true;
  }

  /** The pause before the next try, in milliseconds. */
  down(now: number): number {
    if (this.upSince !== null && now - this.upSince >= HELD_MS) this.tries = 0;
    this.upSince = null;
    const pause = PAUSES_MS[Math.min(this.tries, PAUSES_MS.length - 1)];
    this.tries += 1;
    return pause;
  }
}
