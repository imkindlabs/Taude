// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

interface Row {
  id: string;
  forkedFrom?: string | null;
}

/** For every listed fork the chat it stands under: the first one of its line that is listed too. */
export function forkHeads(rows: readonly Row[]): Map<string, string> {
  const source = new Map(rows.map((row) => [row.id, row.forkedFrom]));
  const heads = new Map<string, string>();
  for (const { id } of rows) {
    const seen = new Set([id]);
    let head = id;
    for (let next = source.get(head); next && source.has(next) && !seen.has(next); next = source.get(head)) {
      seen.add(next);
      head = next;
    }
    if (head !== id) heads.set(id, head);
  }
  return heads;
}

/** The same rows with forks right below their chat. A family stands where the first of it stood, so that
 *  work in a fork brings its chat up along with it. */
export function inFamilies<T extends Row>(rows: readonly T[]): T[] {
  const heads = forkHeads(rows);
  if (heads.size === 0) return [...rows];
  const families = new Map<string, T[]>();
  for (const row of rows) {
    const head = heads.get(row.id) ?? row.id;
    const family = families.get(head) ?? [];
    if (row.id === head) family.unshift(row);
    else family.push(row);
    families.set(head, family);
  }
  return [...families.values()].flat();
}

/** What is on screen of rows that stand in families: the first `limit` of them, without folded forks.
 *  The open chat is never hidden. */
export function shownRows<T extends Row>(
  rows: readonly T[],
  folded: ReadonlySet<string>,
  open: string | null | undefined,
  limit = Number.POSITIVE_INFINITY,
): T[] {
  const heads = forkHeads(rows);
  let families = 0;
  return rows.filter((row) => {
    const head = heads.get(row.id);
    if (!head) families += 1;
    return families <= limit && (!head || !folded.has(head) || row.id === open);
  });
}
