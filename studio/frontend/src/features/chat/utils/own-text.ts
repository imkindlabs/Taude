// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** V8 does not copy a piece this short or longer: it points into the text it was cut from. */
const SHARED_FROM = 13;

/** The same text, held in memory by itself. A piece cut out of a long text keeps all of that text
 *  alive for as long as the piece lives: the steps of one long answer, each cut from the answer as it
 *  stood then, weighed as much as the square of its length. */
export function ownText(text: string): string {
  return text.length < SHARED_FROM ? text : (JSON.parse(JSON.stringify(text)) as string);
}
