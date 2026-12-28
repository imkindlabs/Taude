// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

const kept = new Map<string, string>();
Object.assign(globalThis, {
  window: { history: { state: null } },
  sessionStorage: { getItem: (key: string) => kept.get(key) ?? null, setItem: (key: string, value: string) => kept.set(key, value) },
});
const { samePlace, trackPlaces } = await import("../src/app/places.ts");

test("New chat on an empty chat, or the menu entry of the open page, is not another step", () => {
  assert.ok(samePlace("/chat?new=a", "/chat?new=b"));
  assert.ok(samePlace("/chat", "/chat?new=b"));
  assert.ok(samePlace("/chat?new=a&project=p1", "/chat?new=b&project=p1"));
  assert.ok(samePlace("/hub?tab=discover&model=x%2Fy", "/hub"));
  assert.ok(samePlace("/projects", "/projects"));
});

test("a chat, a folder, a page or a model on it is one", () => {
  assert.equal(samePlace("/chat?thread=a", "/chat?new=b"), false);
  assert.equal(samePlace("/chat?new=a", "/chat?thread=b"), false);
  assert.equal(samePlace("/chat?thread=a", "/chat?thread=b"), false);
  assert.equal(samePlace("/chat?new=a", "/chat?new=b&project=p1"), false);
  assert.equal(samePlace("/chat?project=p1", "/chat?project=p2"), false);
  assert.equal(samePlace("/hub", "/hub?model=x%2Fy"), false);
  assert.equal(samePlace("/hub", "/projects"), false);
});

test("the way back is walked in real steps, and the way forward ends where it was left", () => {
  // A window's own list of places, as the browser keeps it.
  const places = [{ href: "/chat", state: { __TSR_index: 0 } }];
  let at = 0;
  let tell: (event: { action: { type: string } }) => void = () => undefined;
  const go = (to: number, type: string) => { at = to; tell({ action: { type } }); };
  const history = trackPlaces(() => ({
    get location() { return places[at]; },
    push: (href: string) => { places.splice(at + 1, Infinity, { href, state: { __TSR_index: at + 1 } }); go(at + 1, "PUSH"); },
    replace: (href: string) => { places[at] = { href, state: { __TSR_index: at } }; go(at, "REPLACE"); },
    subscribe: (listener: typeof tell) => { tell = listener; return () => undefined; },
  }) as never) as unknown as { push: (href: string) => void };
  for (const href of ["/chat?new=1", "/chat?new=2", "/chat?thread=a", "/hub", "/hub", "/projects"]) history.push(href);
  assert.deepEqual(places.map((place) => place.href), ["/chat?new=2", "/chat?thread=a", "/hub", "/projects"]);
  assert.equal(kept.get("bleep:places-last"), "3");
  go(1, "BACK");
  history.push("/images");
  assert.deepEqual(places.map((place) => place.href), ["/chat?new=2", "/chat?thread=a", "/images"]);
  assert.equal(kept.get("bleep:places-last"), "2");
});
