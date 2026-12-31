// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type DateBucket, dateBucket, dateBucketKey } from "../../library/chats/model.ts";
import type { SidebarListSort, SidebarRowGroup } from "../stores/sidebar-organization-store.ts";
import { forkHeads } from "./fork-families.ts";

/** What a chat is doing, the one that needs somebody first. */
export const ROW_STATUSES = ["asking", "working", "news", "idle"] as const;
export type RowStatus = (typeof ROW_STATUSES)[number];

export interface RowHeading {
  key: string;
  bucket?: DateBucket;
  status?: RowStatus;
}

interface Row {
  id: string;
  title: string;
  createdAt: number;
  updatedAt: number;
  forkedFrom?: string | null;
}

export function sortRows<T extends Row>(rows: readonly T[], sort: SidebarListSort, reverse: boolean): T[] {
  const collate = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" }).compare;
  const usual = (a: T, b: T) => {
    if (sort === "name") return collate(a.title, b.title);
    return sort === "created" ? b.createdAt - a.createdAt : b.updatedAt - a.updatedAt;
  };
  return [...rows].sort((a, b) => (reverse ? usual(b, a) : usual(a, b)) || b.updatedAt - a.updatedAt);
}

/** *rows* in groups, and which row each group begins with. Forks stay with their chat, and the group of a
 *  family is that of the one of them that gave it its place. */
export function groupRows<T extends Row>(
  rows: readonly T[],
  options: {
    group: SidebarRowGroup;
    sort: SidebarListSort;
    reverse: boolean;
    statusOf: (row: T) => RowStatus;
    now?: number;
  },
): { rows: T[]; headings: Map<string, RowHeading> } {
  const { group, reverse, statusOf, now = Date.now() } = options;
  const headings = new Map<string, RowHeading>();
  if (group === "none") return { rows: [...rows], headings };
  const heads = forkHeads(rows);
  const families = new Map<string, T[]>();
  for (const row of rows) {
    const head = heads.get(row.id) ?? row.id;
    families.set(head, [...(families.get(head) ?? []), row]);
  }
  const groups = new Map<string, { heading: RowHeading; rows: T[] }>();
  for (const family of families.values()) {
    const heading: RowHeading = { key: "" };
    if (group === "status") {
      const found = family.map(statusOf);
      heading.status = ROW_STATUSES.find((status) => found.includes(status)) ?? "idle";
      heading.key = heading.status;
    } else {
      const times = family.map((row) => (options.sort === "created" ? row.createdAt : row.updatedAt));
      heading.bucket = dateBucket(reverse ? Math.min(...times) : Math.max(...times), now);
      heading.key = dateBucketKey(heading.bucket);
    }
    const existing = groups.get(heading.key);
    if (existing) existing.rows.push(...family);
    else groups.set(heading.key, { heading, rows: [...family] });
  }
  const ordered = [...groups.values()];
  if (group === "status") {
    const place = ({ heading }: { heading: RowHeading }) => ROW_STATUSES.indexOf(heading.status ?? "idle");
    ordered.sort((a, b) => place(a) - place(b));
  }
  for (const { heading, rows: own } of ordered) {
    const first = own[0];
    if (first) headings.set(first.id, heading);
  }
  return { rows: ordered.flatMap((entry) => entry.rows), headings };
}

export const daysText = (locale: string, days: number): string =>
  new Intl.NumberFormat(locale, { style: "unit", unit: "day", unitDisplay: "long" }).format(days);
