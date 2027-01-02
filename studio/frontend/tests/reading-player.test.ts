// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { lettersIn, placeOf } from "../src/features/chat/voice/reading-mark.ts";
import { barsOf, clock, lengthOf } from "../src/features/chat/voice/reading-wave.ts";

test("bars follow the loudness where it is known and are dots where it is not", () => {
  const view = { pieces: [{ seconds: 2, wave: [1, 0.5] }, { seconds: 2, wave: null }], rest: 4 };
  assert.equal(lengthOf(view), 8);
  assert.deepEqual(barsOf(view, 8), [1, 0.5, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1]);
  assert.equal(barsOf({ pieces: [], rest: 0 }, 3).length, 3);
});

test("the clock counts minutes, then hours", () => {
  assert.deepEqual([0, 9.9, 75, 3675].map(clock), ["0:00", "0:09", "1:15", "1:01:15"]);
});

test("a sentence is found in the message whatever stands between its letters", () => {
  const text = (data: string) => ({ data }) as Text;
  const page = lettersIn([text("The "), text("lamp"), text(" comes first. It costs $5 to fill the lamp up again each morning. The lamp comes first.")]);
  const first = placeOf(page, "The lamp comes first.", 0);
  assert.equal(first?.start, 0);
  assert.equal(page.places[first?.end ? first.end - 1 : 0].offset, 11);
  // The same words again are the later ones.
  assert.ok((placeOf(page, "The lamp comes first.", first?.end ?? 0)?.start ?? 0) > 20);
  // Said with the amount in words, its ends still tell.
  const spoken = placeOf(page, "It costs five dollars to fill the lamp up again each morning.", 0);
  assert.equal(spoken, null, "the beginning has to be on the page");
  assert.ok(placeOf(page, "The lamp comes first. It costs five dollars to fill the lamp up again each morning.", 0));
  assert.equal(placeOf(page, "Nothing of this is there.", 0), null);

  const files = lettersIn([{ data: "The shop has a cart now. cart.js adds up price times amount for every line. 5 ms later the page shows the total." } as Text]);
  const at = (said: string) => {
    const place = placeOf(files, said, 0);
    return place && files.text.slice(place.start, place.end);
  };
  assert.equal(at("cart dot js adds up price times amount for every line."), "cartjsaddsuppricetimesamountforeveryline");
  // Said otherwise at its beginning: the mark begins after that.
  assert.equal(at("5 milliseconds later the page shows the total."), "laterthepageshowsthetotal");
});
