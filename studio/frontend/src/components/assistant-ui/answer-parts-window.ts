// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** The parts of an answer that are on the page. A coding job may go on for hours in one answer, and each
 *  step it takes is a thought, a sentence and a card: with all of them mounted, a thousand steps weigh
 *  half a gigabyte. The latest ones are shown and the others wait behind a line. */

/** About forty steps. */
export const KEEP_PARTS = 120;
/** So that the line moves now and then, and not at every step. */
export const SLACK_PARTS = 60;
/** How far the start may move to keep a group of tool calls or thoughts in one piece. */
const WHOLE_GROUP_PARTS = 40;

export type PartRange =
  | { type: "single"; index: number }
  | { type: "tools" | "thoughts"; startIndex: number; endIndex: number };

const groupOf = (type: string): "tools" | "thoughts" | null =>
  type === "tool-call" ? "tools" : type === "reasoning" ? "thoughts" : null;

/** Neighbouring tool calls belong together, and so do neighbouring thoughts, from `from` on. */
export function rangesFrom(types: readonly string[], from: number): PartRange[] {
  const ranges: PartRange[] = [];
  for (let index = from; index < types.length; index += 1) {
    const group = groupOf(types[index]);
    const last = ranges.at(-1);
    if (group === null) ranges.push({ type: "single", index });
    else if (last && last.type === group) last.endIndex = index;
    else ranges.push({ type: group, startIndex: index, endIndex: index });
  }
  return ranges;
}

/** The start of the group `at` lies in, unless the group is so long that it has to be cut. */
function groupStart(types: readonly string[], at: number): number {
  const group = at < types.length ? groupOf(types[at]) : null;
  if (group === null) return at;
  let start = at;
  while (start > 0 && groupOf(types[start - 1]) === group) {
    start -= 1;
    if (at - start > WHOLE_GROUP_PARTS) return at;
  }
  return start;
}

/** Where an answer starts on the page, given where it started so far. It only ever moves on. */
export function movedOn(types: readonly string[], from: number): number {
  if (types.length - from <= KEEP_PARTS + SLACK_PARTS) return Math.min(from, types.length);
  return Math.max(from, groupStart(types, types.length - KEEP_PARTS));
}

/** One page further back. */
export function furtherBack(types: readonly string[], from: number): number {
  const at = from - KEEP_PARTS;
  return at <= SLACK_PARTS ? 0 : groupStart(types, at);
}

/** Where it has to start for `part` to be there, with a little of what led to it. */
export function startWith(types: readonly string[], part: number): number {
  const at = part - 6;
  return at <= SLACK_PARTS ? 0 : groupStart(types, at);
}

/** What the line above says is waiting: tool calls, or whatever there is when there are none. */
export function stepsBefore(types: readonly string[], from: number): number {
  let calls = 0;
  for (let index = 0; index < from; index += 1) if (types[index] === "tool-call") calls += 1;
  return calls || from;
}
