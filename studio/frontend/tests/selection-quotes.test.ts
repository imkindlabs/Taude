// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { passagePieces } from "../src/features/chat/quotes/passage-pieces.ts";
import { settledQuotes, useSelectionQuotes } from "../src/features/chat/quotes/selection-quotes-store.ts";
import {
  annotationsContentText,
  parseAnnotationsContent,
} from "../src/features/chat/utils/document-annotations.ts";
import { readSrc } from "./helpers/kit.ts";

test("chat annotations round-trip, comment optional", () => {
  const annotations = {
    file: "Release notes",
    chat: true,
    items: [
      { quote: "Remote access", request: "Windows too?" },
      { quote: "New models", request: "" },
    ],
  };
  const text = annotationsContentText(annotations);
  assert.match(
    text,
    /^<document_annotations file="Release notes" chat="true">/,
  );
  assert.deepEqual(parseAnnotationsContent(text), annotations);
  assert.equal(
    parseAnnotationsContent(
      annotationsContentText({ file: "a.pdf", items: [] }),
    )?.chat,
    undefined,
  );
});

test("quotes are kept per chat", () => {
  const store = useSelectionQuotes.getState();
  const id = store.add("a", "alpha", null);
  store.add("b", "beta", null);
  store.setComment("a", id, " note ");
  assert.equal(useSelectionQuotes.getState().byThread.a?.[0]?.comment, "note");
  store.clear("a");
  assert.equal(useSelectionQuotes.getState().byThread.a, undefined);
  assert.equal(useSelectionQuotes.getState().byThread.b?.length, 1);
  store.clear("b");
});

test("quotes are staged after the send gates, before the queue branch", () => {
  const source = readSrc("components/assistant-ui/thread.tsx");
  const submit = source.indexOf("const handleSubmit = useCallback(");
  const stage = source.indexOf("stageSelectionQuotes(intent)", submit);
  assert.ok(
    stage > source.indexOf("if (disabled || shouldBlockSend()) {", submit),
  );
  assert.ok(stage < source.indexOf("const liveThreadIsRunning =", stage));
});

test("Read aloud speaks the selection once, and never a stale one", async () => {
  const { readSelectionNext, takeReadSelection } = await import(
    "../src/features/chat/voice/read-aloud-selection.ts"
  );
  readSelectionNext("just this", 1000);
  assert.equal(takeReadSelection(1500), "just this");
  assert.equal(takeReadSelection(1600), null);
  readSelectionNext("too old", 1000);
  assert.equal(takeReadSelection(4000), null);
  assert.match(
    readSrc("features/chat/adapters/studio-speech-synthesis-adapter.ts"),
    /takeReadSelection\(\);[\s\S]{0,120}selected \?\? \(routed \? routed\.text : spokenText\)/,
  );
});

test("a triple-click boundary may not pull in later messages; reopening drops a stale draft", () => {
  const layer = readSrc("components/assistant-ui/selection-quote-layer.tsx");
  // The selection's last text node must sit in the same reply as its first.
  assert.match(layer, /!reply\.contains\(last\)/);
  assert.match(
    layer,
    /typed\.session === session \? typed\.text : \(editing\?\.comment \?\? ""\)/,
  );
});

test("parked sends stage quotes; focus leaving the comment form saves it", () => {
  const source = readSrc("components/assistant-ui/thread.tsx");
  const release = source.indexOf(
    "// Fire the parked send once all waits clear",
  );
  // With the parked send's own follow-up behavior, not the current default.
  const staged = source.indexOf(
    "stageQuotesRef.current(\n        followUpSubmitIntent(useChatPreferencesStore.getState().followUpBehavior, behavior),",
    release,
  );
  assert.ok(staged > release);
  assert.ok(staged < source.indexOf("sendReservedComposer();", release));
  assert.match(
    readSrc("components/assistant-ui/selection-quote-layer.tsx"),
    /addEventListener\("focusin", onFocusIn, true\)/,
  );
});

test("a whole-paragraph selection is read from its text, not from the next block's button", () => {
  const layer = readSrc("components/assistant-ui/selection-quote-layer.tsx");
  assert.match(
    layer,
    /selectedTextNodes\(selected\)\.filter\(\s*\(text\) => !text\.parentElement\?\.closest\(EDITABLE_SELECTOR\),?\s*\)/,
  );
  assert.match(
    layer,
    /!\(text === range\.endContainer && range\.endOffset === 0\)/,
  );
});

test("a passage joins the message once its reply is done; Escape before that drops it", () => {
  const store = useSelectionQuotes.getState();
  const kept = store.add("c", "kept", null, true);
  store.openEditor({ threadKey: "c", id: kept, speak: true });
  assert.deepEqual(settledQuotes(useSelectionQuotes.getState().byThread.c), []);
  store.setComment("c", kept, "why?");
  store.openEditor(null);
  assert.deepEqual(settledQuotes(useSelectionQuotes.getState().byThread.c), [{ id: kept, text: "kept", comment: "why?" }]);
  const dropped = store.add("c", "dropped", null, true);
  store.openEditor({ threadKey: "c", id: dropped });
  store.remove("c", dropped);
  assert.equal(useSelectionQuotes.getState().editing, null);
  assert.equal(settledQuotes(useSelectionQuotes.getState().byThread.c).length, 1);
  store.clear("c");
  assert.match(
    readSrc("components/assistant-ui/selection-quote-layer.tsx"),
    /quote\.id === open\.id && quote\.fresh\)\) \{\s*store\.remove\(threadKey, open\.id\);/,
  );
});

test("a quoted formula is drawn, and money is not a formula", () => {
  assert.deepEqual(passagePieces("The balance is $P \\cdot 1.05^{19}$, more."), [
    { text: "The balance is ", formula: false },
    { text: "P \\cdot 1.05^{19}", formula: true },
    { text: ", more.", formula: false },
  ]);
  assert.deepEqual(passagePieces("$$\nE = mc^2\n$$"), [{ text: "E = mc^2", formula: true }]);
  for (const plain of ["It costs $5 and $10 more", "from $20$30", "no formula", "$ x_1 $"]) {
    assert.deepEqual(passagePieces(plain), [{ text: plain, formula: false }]);
  }
});

test("a quoted response is shown without its marks, and code that only looks like them stays", () => {
  const shown = (text: string) => passagePieces(text).map((piece) => piece.text).join("");
  assert.equal(
    shown("## Two things\n**The lamp has to be checked first**, see [the log](https://example.com) and `lamp.py`."),
    "Two things\nThe lamp has to be checked first, see the log and lamp.py.",
  );
  assert.equal(shown("```python\nprint(1)\n```\nDone."), "print(1)\nDone.");
  for (const code of ["2 ** 3 ** 4", "f(a**b, c**d)", "#1 and #2", "list[0](x y)"]) assert.equal(shown(code), code);
});

test("closing the box never throws away what is still being said", () => {
  const layer = readSrc("components/assistant-ui/selection-quote-layer.tsx");
  assert.match(layer, /if \(listeningRef\.current\) \{\s*return;/);
  assert.match(readSrc("components/assistant-ui/quote-note.tsx"), /saveOnceWritten\.current = true;\s*stop\(\);/);
});
