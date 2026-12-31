// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// Records the desktop's bat as plain rectangles for the phone app (ui/Mascot.kt draws them):
//   node --experimental-strip-types android/mascot/frames.mts
// Run it again whenever his drawing (studio/frontend/src/assets/bat.js) changes.
import { writeFileSync } from "node:fs";
import { deflateRawSync } from "node:zlib";
import { ACTS, STAGE, TALL, baseOf, blocks, lengthOf, palette, stillOf } from "../../studio/frontend/src/assets/bat.js";

const target = new URL("../app/src/main/res/raw/mascot.bin", import.meta.url);

// "BAT1", rate, stage, floor, how tall he is, 32 colours for a dark and 32 for a light page, and per act: its name, how
// high above the floor his square starts, the frame for when nothing moves, and the frames of his good and his evil side.
// A frame is a number of rectangles and, for each, its colour, x, y, width and height (255: as the frame before).
const bytes: number[] = [];
const byte = (value: number) => {
  if (!Number.isInteger(value) || value < 0 || value > 255) throw new Error(`Not a byte: ${value}`);
  bytes.push(value);
};
const word = (text: string) => {
  for (const letter of text) byte(letter.charCodeAt(0));
};
word("BAT1");
for (const value of [STAGE.fps, STAGE.width, STAGE.height, STAGE.floor, TALL]) byte(value);
for (const dark of [true, false])
  for (const colour of palette(dark)) for (const at of [1, 3, 5]) byte(Number.parseInt(colour.slice(at, at + 2) || "0", 16));
byte(ACTS.length);
for (const act of ACTS) {
  byte(act.length);
  word(act);
  byte(baseOf(act));
  byte(Math.round(stillOf(act) * STAGE.fps));
  const count = Math.round(lengthOf(act) * STAGE.fps);
  byte(count);
  for (const evil of [false, true]) {
    let last = "";
    for (let at = 0; at < count; at++) {
      const now = blocks(act, at / STAGE.fps, evil);
      const text = JSON.stringify(now);
      if (text === last) {
        byte(255);
        continue;
      }
      last = text;
      if (now.length > 254) throw new Error(`Too many pieces in ${act}`);
      byte(now.length);
      // One kind of number after the other packs far smaller.
      for (const at of [4, 0, 1, 2, 3]) for (const rectangle of now) byte(rectangle[at]);
    }
  }
}
const packed = deflateRawSync(Buffer.from(bytes), { level: 9 });
writeFileSync(target, packed);
console.log(`${ACTS.length} acts, ${bytes.length} bytes, ${packed.length} packed`);
