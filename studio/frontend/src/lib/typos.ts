// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { foldSearchText } from "./search-match.ts";

const WORDS = /[^\p{L}\p{M}\p{N}]+/u;

/** One letter wrong, missing, added, or two neighbours swapped. */
function oneSlip(a: string, b: string): boolean {
  const [short, long] = a.length <= b.length ? [a, b] : [b, a];
  if (long.length - short.length > 1) return false;
  let at = 0;
  while (at < short.length && short[at] === long[at]) at++;
  if (short.length < long.length) return short.slice(at) === long.slice(at + 1);
  return (
    short.slice(at + 1) === long.slice(at + 1) ||
    (short[at] === long[at + 1] && short[at + 1] === long[at] && short.slice(at + 2) === long.slice(at + 2))
  );
}

/** Its letters in the right order with some left out: "drk" for "dark". */
function lettersOf(typed: string, word: string): boolean {
  let at = 0;
  for (const letter of word) if (letter === typed[at]) at++;
  return at === typed.length;
}

function meant(typed: string, word: string): boolean {
  if (word.startsWith(typed)) return true;
  if (typed.length < 3 || typed[0] !== word[0]) return false;
  if (typed.length * 2 >= word.length && lettersOf(typed, word)) return true;
  if (typed.length < 4) return false;
  // The word may still be unfinished: "settng" for "settings".
  return [0, 1, -1].some((more) => oneSlip(typed, word.slice(0, typed.length + more))) || oneSlip(typed, word);
}

/** Whether every word typed is a slip of the pen for one of the words in `texts`, or all of it for the first text. */
export function meansOneOf(typed: string, texts: readonly string[]): boolean {
  const terms = foldSearchText(typed).split(WORDS).filter(Boolean);
  if (terms.length === 0) return false;
  const words = texts.flatMap((text) => foldSearchText(text).split(WORDS).filter(Boolean));
  if (terms.every((term) => words.some((word) => meant(term, word)))) return true;
  const name = foldSearchText(texts[0] ?? "").split(WORDS).join("");
  const whole = terms.join("");
  return whole.length >= 4 && whole[0] === name[0] && whole.length * 5 >= name.length * 3 && lettersOf(whole, name);
}
