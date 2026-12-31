// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** The pixels that pour back from the knob while the effort bar stands at its highest stop. */

/** One cell and its gap, in CSS pixels. */
export const CELL = 5;
const GAP = 1;
/** How long the stream takes to reach the far end once the knob arrives. */
const IGNITE_MS = 620;
const FADE_MS = 260;

type Rgb = readonly [number, number, number];
const EMBER: Rgb = [92, 8, 16];
const LOGO_RED: Rgb = [255, 20, 32];
const HOT: Rgb = [255, 206, 200];

/** A repeatable pseudo-random number in 0..1 for a cell. */
export function cellNoise(x: number, y: number): number {
  let h = Math.imul(x, 374761393) + Math.imul(y, 668265263);
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  return ((h ^ (h >>> 16)) >>> 0) / 4294967296;
}

function drift(x: number, row: number): number {
  const at = Math.floor(x);
  const f = x - at;
  const ease = f * f * (3 - 2 * f);
  return cellNoise(at, row) * (1 - ease) + cellNoise(at + 1, row) * ease;
}

const smooth = (edge0: number, edge1: number, x: number) => {
  const f = Math.min(1, Math.max(0, (x - edge0) / (edge1 - edge0)));
  return f * f * (3 - 2 * f);
};

const mix = (a: Rgb, b: Rgb, f: number): Rgb => [
  a[0] + (b[0] - a[0]) * f,
  a[1] + (b[1] - a[1]) * f,
  a[2] + (b[2] - a[2]) * f,
];

/**
 * How bright one cell is, 0..1. `back` is its distance behind the knob as a share of the track,
 * `front` how far the stream has poured. Rows run at their own speeds, which is what makes it uneven.
 */
export function cellHeat(back: number, column: number, row: number, seconds: number, front: number): number {
  if (back < 0 || back > front) return 0;
  const speed = 7 + cellNoise(row, 91) * 9;
  const flow = column + seconds * speed;
  const body = drift(flow * 0.42, row) * 0.75 + drift(flow * 0.13, row + 40) * 0.55;
  // Sparks: rare cells in a slower lattice that ride the same row.
  const spark = cellNoise(Math.floor(flow / 1.6), row + 200) > 0.93 ? 0.85 : 0;
  const fall = (1 - back) ** 1.35;
  const lip = 1 - smooth(front - 0.16, front, back);
  return Math.min(1, (body * 0.78 + spark * (0.35 + fall * 0.65)) * (0.12 + fall * 0.98) * lip);
}

export interface EffortStream {
  /** The knob's left edge in CSS pixels, and whether the bar stands at its highest stop. */
  set: (state: { edge: number; on: boolean }) => void;
  stop: () => void;
}

/** Draws only while there is something to see, at about 30 frames a second. */
export function startEffortStream(canvas: HTMLCanvasElement, still: boolean): EffortStream {
  const ctx = canvas.getContext("2d");
  let edge = 0;
  let on = false;
  let since = 0;
  let heat = 0;
  let last = 0;
  let frame = 0;
  let stopped = false;
  let opened = false;

  const paint = (now: number) => {
    if (!ctx) return;
    const ratio = window.devicePixelRatio || 1;
    const width = canvas.clientWidth;
    const height = canvas.clientHeight;
    if (canvas.width !== Math.round(width * ratio) || canvas.height !== Math.round(height * ratio)) {
      canvas.width = Math.round(width * ratio);
      canvas.height = Math.round(height * ratio);
    }
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
    ctx.clearRect(0, 0, width, height);
    if (heat <= 0 || edge <= 0) return;
    const rows = Math.floor((height + GAP) / CELL);
    const top = (height - (rows * CELL - GAP)) / 2;
    const columns = Math.ceil(edge / CELL);
    const front = still ? 1.2 : ((now - since) / IGNITE_MS) * 1.2;
    for (let c = 0; c < columns; c++) {
      // Counted from the knob, so the grid is never cut beside it.
      const x = edge - (c + 1) * CELL + GAP;
      const back = (c * CELL) / edge;
      for (let r = 0; r < rows; r++) {
        const glow = cellHeat(back, -c, r, still ? 3 : now / 1000, front);
        if (glow < 0.03) continue;
        const color =
          glow < 0.55 ? mix(EMBER, LOGO_RED, glow / 0.55) : mix(LOGO_RED, HOT, ((glow - 0.55) / 0.45) ** 1.6 * 0.9);
        ctx.globalAlpha = heat * Math.min(1, 0.25 + glow * 1.2);
        ctx.fillStyle = `rgb(${color[0] | 0} ${color[1] | 0} ${color[2] | 0})`;
        ctx.fillRect(x, top + r * CELL, CELL - GAP, CELL - GAP);
      }
    }
    ctx.globalAlpha = 1;
  };

  const tick = (now: number) => {
    if (stopped) return;
    if (now - last >= 32 || last === 0) {
      const step = last === 0 ? 16 : now - last;
      last = now;
      heat = on ? Math.min(1, heat + step / 120) : Math.max(0, heat - step / FADE_MS);
      paint(now);
    }
    frame = on || heat > 0 ? requestAnimationFrame(tick) : 0;
  };

  return {
    set: (next) => {
      edge = next.edge;
      if (next.on && !on) since = performance.now();
      on = next.on;
      // Opened on the highest stop already: the stream has long arrived, so it is there in full at once.
      if (on && !opened && !still) {
        since -= IGNITE_MS;
        heat = 1;
        paint(performance.now());
      }
      opened = true;
      if (still) {
        heat = on ? 1 : 0;
        paint(performance.now());
      } else if (frame === 0 && (on || heat > 0)) {
        last = 0;
        frame = requestAnimationFrame(tick);
      }
    },
    stop: () => {
      stopped = true;
      cancelAnimationFrame(frame);
    },
  };
}
