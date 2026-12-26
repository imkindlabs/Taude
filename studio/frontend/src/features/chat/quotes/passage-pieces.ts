// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

export type PassagePiece = { text: string; formula: boolean };

// $$…$$, or $…$ hugging its content and not followed by a digit, so "$5 and $10" stays money.
const DOLLARS = /\$\$([^$]+)\$\$|\$(?!\s)([^$\n]+?)(?<!\s)\$(?!\d)/g;
// One letter, or something only a formula has.
const FORMULA = /^[A-Za-z]$|[\\^_={}]/;

export function passagePieces(text: string): PassagePiece[] {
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
