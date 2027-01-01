// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Pieces said by the voice of the device. It makes no recording, and holding it means stopping and starting again. */

import type { Playing, ReadyPiece } from "./reading-session.ts";

/** Says `text` and returns what stops it. `reached` is told the letter it has got to, where the voice says so. */
export type Say = (
  text: string,
  rate: number,
  told: { reached: (letter: number) => void; ended: () => void; failed: (error: unknown) => void },
) => () => void;

/** The beginning of the word at `letter`. */
export function wordAt(text: string, letter: number): number {
  const at = Math.min(text.length, Math.max(0, Math.round(letter)));
  return at === 0 ? 0 : text.lastIndexOf(" ", at - 1) + 1;
}

export function devicePiece(text: string, say: Say): ReadyPiece {
  return {
    seconds: null,
    wave: null,
    release: () => {},
    start: ({ from, seconds, rate }, { ended, failed }): Playing => {
      const perLetter = seconds / Math.max(1, text.length);
      let speed = rate;
      let letter = wordAt(text, from / perLetter);
      let since = performance.now();
      let quiet: (() => void) | null = null;
      const at = () => {
        const gone = quiet ? ((performance.now() - since) / 1000) * speed : 0;
        return Math.min(seconds, letter * perLetter + gone);
      };
      const speak = () => {
        const beginning = letter;
        let mine = true;
        since = performance.now();
        const stop = say(text.slice(beginning), speed, {
          reached: (count) => {
            if (!mine) return;
            letter = beginning + count;
            since = performance.now();
          },
          ended: () => mine && ended(),
          failed: (error) => mine && failed(error),
        });
        quiet = () => {
          mine = false;
          stop();
        };
      };
      const hush = () => {
        letter = wordAt(text, at() / perLetter);
        quiet?.();
        quiet = null;
      };
      speak();
      return {
        at,
        pause: hush,
        resume: speak,
        setRate: (next) => {
          const speaking = quiet !== null;
          if (speaking) hush();
          speed = next;
          if (speaking) speak();
        },
        stop: () => {
          quiet?.();
          quiet = null;
        },
      };
    },
  };
}
