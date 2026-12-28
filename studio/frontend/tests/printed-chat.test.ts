// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { PRINTING, PRINT_PATH, openForPrint, watchPrinting } from "../src/components/assistant-ui/printed-chat.ts";

class Box {
  marks = new Set<string>();
  classes = new Set<string>();
  style = { colorScheme: "" };
  clientHeight = 600;
  ownerDocument: { documentElement: Box };
  parentElement: Box | null;
  constructor(parentElement: Box | null) {
    this.parentElement = parentElement;
    this.ownerDocument = parentElement?.ownerDocument ?? { documentElement: this };
  }
  setAttribute(name: string) { this.marks.add(name); }
  removeAttribute(name: string) { this.marks.delete(name); }
  closest(what: string) {
    for (let at: Box | null = this; at; at = at.parentElement) if (at.marks.has(what.slice(1, -1))) return at;
    return null;
  }
  classList = {
    contains: (name: string) => this.classes.has(name),
    add: (name: string) => this.classes.add(name),
    remove: (name: string) => this.classes.delete(name),
  };
}

function page() {
  const html = new Box(null);
  html.classes.add("dark");
  html.style.colorScheme = "dark";
  const body = new Box(html);
  const main = new Box(body);
  return { html, body, main, sidebar: new Box(body), chat: new Box(main) };
}

test("the way down to the conversation is marked, on white paper, and all of it is undone", () => {
  const { html, body, main, sidebar, chat } = page();
  const undo = openForPrint(chat as unknown as HTMLElement);
  assert.deepEqual([body, main, chat, sidebar, html].map((x) => x.marks.has(PRINT_PATH)), [true, true, true, false, false]);
  assert.ok(html.marks.has(PRINTING));
  assert.deepEqual([html.classes.has("dark"), html.style.colorScheme], [false, "light"]);
  undo();
  assert.deepEqual([body, main, chat, html].flatMap((x) => [...x.marks]), []);
  assert.deepEqual([html.classes.has("dark"), html.style.colorScheme], [true, "dark"]);
});

test("only a conversation on the screen is printed, both of them in a comparison", (t) => {
  const before = globalThis.window;
  const events = new EventTarget();
  globalThis.window = events as unknown as typeof window;
  t.after(() => { globalThis.window = before; });
  const { html, main, chat } = page();
  const second = new Box(main);
  const hidden = new Box(main);
  hidden.clientHeight = 0;
  const behind = new Box(main);
  behind.marks.add("inert");
  const stops = [chat, second, hidden, behind].map((x) => watchPrinting(x as unknown as HTMLElement));
  events.dispatchEvent(new Event("beforeprint"));
  assert.deepEqual([chat, second, hidden, behind].map((x) => x.marks.has(PRINT_PATH)), [true, true, false, false]);
  events.dispatchEvent(new Event("afterprint"));
  assert.equal(chat.marks.size + second.marks.size + main.marks.size, 0);
  assert.ok(html.classes.has("dark"));
  events.dispatchEvent(new Event("beforeprint"));
  for (const stop of stops) stop();
  assert.ok(html.classes.has("dark") && !html.marks.has(PRINTING));
});
