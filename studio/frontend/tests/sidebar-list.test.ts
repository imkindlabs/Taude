// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { daysText, groupRows, type RowStatus, sortRows } from "../src/features/chat/lib/sidebar-list.ts";

const DAY = 86_400_000;
const NOW = new Date(2026, 11, 20, 12).getTime();
const row = (id: string, daysAgo: number, more: Record<string, unknown> = {}) => ({
  id,
  title: id,
  createdAt: NOW - 100 * DAY,
  updatedAt: NOW - daysAgo * DAY,
  forkedFrom: null as string | null,
  ...more,
});
const ids = (rows: { id: string }[]) => rows.map(({ id }) => id).join(" ");
const heads = (headings: Map<string, { key: string }>) => [...headings].map(([id, { key }]) => `${id}:${key}`).join(" ");
const plain = { sort: "updated" as const, reverse: false, statusOf: (): RowStatus => "idle", now: NOW };

test("each order has its direction", () => {
  const rows = [
    row("a", 3, { title: "Chat 10", createdAt: 1 }),
    row("b", 1, { title: "chat 2", createdAt: 3 }),
    row("c", 2, { title: "Äpfel", createdAt: 2 }),
  ];
  assert.equal(ids(sortRows(rows, "updated", false)), "b c a");
  assert.equal(ids(sortRows(rows, "updated", true)), "a c b");
  assert.equal(ids(sortRows(rows, "created", false)), "b c a");
  assert.equal(ids(sortRows(rows, "created", true)), "a c b");
  assert.equal(ids(sortRows(rows, "name", false)), "c b a");
  assert.equal(ids(sortRows(rows, "name", true)), "a b c");
});

test("rows by date get a heading where the day changes", () => {
  const rows = [row("a", 0), row("b", 0.2), row("c", 1), row("d", 4), row("e", 60)];
  const { rows: out, headings } = groupRows(rows, { ...plain, group: "date" });
  assert.equal(ids(out), "a b c d e");
  assert.equal(heads(headings), "a:today c:yesterday d:week e:older:2026-9");
  assert.equal(groupRows(rows, { ...plain, group: "none" }).headings.size, 0);
});

test("oldest first turns the groups around as well", () => {
  const rows = sortRows([row("a", 0), row("c", 1), row("d", 4)], "updated", true);
  assert.equal(heads(groupRows(rows, { ...plain, reverse: true, group: "date" }).headings), "d:week c:yesterday a:today");
});

test("by status the chat that waits for somebody stands on top, each group in the list's order", () => {
  const status: Record<string, RowStatus> = { b: "working", d: "asking", e: "news", f: "working" };
  const rows = ["a", "b", "c", "d", "e", "f"].map((id, i) => row(id, i));
  const { rows: out, headings } = groupRows(rows, { ...plain, group: "status", statusOf: ({ id }) => status[id] ?? "idle" });
  assert.equal(ids(out), "d b f e a c");
  assert.equal(heads(headings), "d:asking b:working e:news a:idle");
});

test("forks stay below their chat, in the group of the busiest of them", () => {
  const rows = [row("fork", 0, { forkedFrom: "chat" }), row("other", 0.1), row("chat", 9)];
  const families = [rows[2], rows[0], rows[1]] as typeof rows;
  const byDate = groupRows(families, { ...plain, group: "date" });
  assert.equal(ids(byDate.rows), "chat fork other");
  assert.equal(heads(byDate.headings), "chat:today");
  const byStatus = groupRows(families, { ...plain, group: "status", statusOf: ({ id }) => (id === "fork" ? "news" : "idle") });
  assert.equal(heads(byStatus.headings), "chat:news other:idle");
});

test("a number of days is written as the language does", () => {
  assert.equal(daysText("en", 1), "1 day");
  assert.equal(daysText("en", 30), "30 days");
  assert.equal(daysText("de", 7), "7 Tage");
});
