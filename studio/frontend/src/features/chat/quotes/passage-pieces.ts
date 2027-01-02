// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export type PassagePiece = { text: string; formula: boolean };

// $$…$$, or $…$ hugging its content and not followed by a digit, so "$5 and $10" stays money.
const DOLLARS = /\$\$([^$]+)\$\$|\$(?!\s)([^$\n]+?)(?<!\s)\$(?!\d)/g;
// One letter, or something only a formula has.
const FORMULA = /^[A-Za-z]$|[\\^_={}]/;

// A whole response is quoted as it was written. Marks count only around words, so "2 ** 3 ** 4" and "a**b" stay.
const marked = (mark: string) => new RegExp(`(?<![\\p{L}\\p{N}])${mark}(?=\\S)(.+?)(?<=\\S)${mark}(?![\\p{L}\\p{N}])`, "gu");
const BOLD = marked("\\*\\*");
const CODE = marked("`");

function withoutMarks(text: string): string {
  return text
    .replace(/^```.*\n?/gm, "")
    .replace(/^#{1,6} +(?=\S)/gm, "")
    .replace(/!?\[([^\]\n]+)\]\([^)\s]+\)/g, "$1")
    .replace(BOLD, "$1")
    .replace(CODE, "$1");
}

export function passagePieces(quoted: string): PassagePiece[] {
  const text = withoutMarks(quoted);
  const pieces: PassagePiece[] = [];
  let from = 0;
  for (const match of text.matchAll(DOLLARS)) {
    const source = (match[1] ?? match[2]).trim();
    if (!FORMULA.test(source)) continue;
    if (match.index > from) pieces.push({ text: text.slice(from, match.index), formula: false });
    pieces.push({ text: source, formula: true });
    from = match.index + match[0].length;
  }
  if (from < text.length) pieces.push({ text: text.slice(from), formula: false });
  return pieces;
}
