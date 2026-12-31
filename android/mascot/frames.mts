// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// Records the desktop's mascot as plain rectangles for the phone app (ui/Mascot.kt draws them):
//   node --experimental-strip-types android/mascot/frames.mts
// Run it again whenever his player (assets/bleep.js) or one of his acts changes.
import { readFileSync, writeFileSync } from "node:fs";
import { deflateRawSync } from "node:zlib";
import { HUSH_REST_SECONDS, HUSH_SECONDS, hushPose } from "../../studio/frontend/src/components/hush-pose.ts";

const FPS = 30;
/** Steps in one block. */
const UNIT = 64;
const player = new URL("../../studio/frontend/src/assets/bleep.js", import.meta.url);
const target = new URL("../app/src/main/res/raw/mascot.bin", import.meta.url);

const world = globalThis as Record<string, any>;
world.requestAnimationFrame = () => 0;
world.cancelAnimationFrame = () => 0;
(0, eval)(readFileSync(player, "utf8"));
const bleep = world.Bleep;
const [width, height] = bleep.size as [number, number];

type Turned = [number, number, number, number, number, number];
type Drawn = { color: string; box: [number, number, number, number]; at: Turned; alpha: number };

/** Stands in for a canvas and writes down each rectangle. */
class Paper {
  fillStyle = "";
  globalAlpha = 1;
  drawn: Drawn[] = [];
  private at: Turned = [1, 0, 0, 1, 0, 0];
  private kept: Turned[] = [];
  setTransform(...at: Turned) {
    this.at = at;
  }
  clearRect() {}
  save() {
    this.kept.push([...this.at]);
  }
  restore() {
    this.at = this.kept.pop() ?? this.at;
  }
  translate(x: number, y: number) {
    const [a, b, c, d, e, f] = this.at;
    this.at = [a, b, c, d, a * x + c * y + e, b * x + d * y + f];
  }
  rotate(by: number) {
    const [a, b, c, d, e, f] = this.at;
    const [cos, sin] = [Math.cos(by), Math.sin(by)];
    this.at = [a * cos + c * sin, b * cos + d * sin, c * cos - a * sin, d * cos - b * sin, e, f];
  }
  fillRect(x: number, y: number, w: number, h: number) {
    this.drawn.push({ color: this.fillStyle, box: [x, y, w, h], at: [...this.at], alpha: this.globalAlpha });
  }
}

const colors: string[] = [];
const colorAt = (color: string): number => (colors.includes(color) ? colors.indexOf(color) : colors.push(color) - 1);

function frame(pose: unknown): number[][] {
  const paper = new Paper();
  bleep.draw(paper, width * UNIT, height * UNIT, pose, undefined);
  return paper.drawn
    .filter(({ box }) => box[2] > 0 && box[3] > 0)
    .map(({ color, box: [x, y, w, h], at: [a, b, c, , e, f], alpha }) => {
      if (alpha !== 1) throw new Error("The phone draws nothing see-through");
      const turned = Math.abs(b) > 1e-6 || Math.abs(c) > 1e-6;
      return turned
        ? [colorAt(color) | 128, x, y, x + w, y + h, e, f, (Math.atan2(b, a) * 18000) / Math.PI]
        : [colorAt(color), x + e, y + f, x + w + e, y + h + f];
    });
}

const acts: { name: string; seconds: number; pose: (t: number) => unknown }[] = [
  ...[...bleep.states, ...bleep.crew].map((name: string) => ({
    name,
    seconds: bleep.length(name) as number,
    pose: (t: number) => bleep.pose(name, t),
  })),
  // The start of a private chat: once "hush", and from then on "hushed".
  { name: "hush", seconds: HUSH_SECONDS, pose: (t) => hushPose(t, bleep.rest()) },
  { name: "hushed", seconds: HUSH_REST_SECONDS, pose: (t) => hushPose(HUSH_SECONDS + t, bleep.rest()) },
];

const recorded = acts.map(({ name, seconds, pose }) => ({
  name,
  frames: Array.from({ length: Math.max(1, Math.round(seconds * FPS)) }, (_, at) => frame(pose(at / FPS))),
}));

// "BLM1", rate, stage, unit, colours, and per act: name, number of frames, and per frame its rectangles (255: as before).
const bytes: number[] = [];
const byte = (value: number) => bytes.push(value & 255);
const short = (value: number) => {
  const whole = Math.max(-32768, Math.min(32767, Math.round(value)));
  bytes.push((whole >> 8) & 255, whole & 255);
};
const word = (text: string) => {
  for (const letter of text) byte(letter.charCodeAt(0));
};
word("BLM1");
for (const value of [FPS, width, height, UNIT, colors.length]) byte(value);
for (const color of colors) {
  if (!/^#[0-9a-f]{6}$/i.test(color)) throw new Error(`Not a plain colour: ${color}`);
  for (const at of [1, 3, 5]) byte(Number.parseInt(color.slice(at, at + 2), 16));
}
byte(recorded.length);
for (const { name, frames } of recorded) {
  byte(name.length);
  word(name);
  short(frames.length);
  let last = "";
  for (const rectangles of frames) {
    const now = JSON.stringify(rectangles);
    if (now === last) {
      byte(255);
      continue;
    }
    last = now;
    if (rectangles.length > 254) throw new Error(`Too many pieces in ${name}`);
    byte(rectangles.length);
    for (const [head, ...rest] of rectangles) {
      byte(head);
      rest.forEach(short);
    }
  }
}
const packed = deflateRawSync(Buffer.from(bytes), { level: 9 });
writeFileSync(target, packed);
console.log(`${recorded.length} acts, ${colors.length} colours, ${packed.length} bytes`);
