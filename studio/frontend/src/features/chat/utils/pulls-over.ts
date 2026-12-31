// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Which of the pull requests that were waiting are over now, and which wait. One whose chat is still
 *  working or on screen keeps waiting, so nothing is put away under anybody. */
export function sortPulls(
  waiting: readonly string[],
  byThread: Readonly<Record<string, { state: string }>>,
  busy: (id: string) => boolean,
): { over: string[]; waiting: string[] } {
  const isLive = (id: string) => byThread[id]?.state === "open" || byThread[id]?.state === "draft";
  const ended = waiting.filter((id) => byThread[id] && !isLive(id));
  return {
    over: ended.filter((id) => !busy(id)),
    waiting: [...Object.keys(byThread).filter(isLive), ...ended.filter(busy)],
  };
}
