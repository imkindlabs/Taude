// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import {
  dictationKey,
  dictationProducedText,
  dictationSendBlocked,
  shouldSubmitDictation,
} from "../src/features/chat/utils/dictation-send.ts";

test("a transcript into an empty composer sends", () => {
  assert.equal(dictationProducedText("", "hello there"), true);
});

test("a transcript appended to a draft sends", () => {
  assert.equal(dictationProducedText("draft", "draft hello there"), true);
});

test("silence with an empty composer sends nothing", () => {
  assert.equal(dictationProducedText("", ""), false);
});

test("silence keeps a pre-recording draft instead of sending it", () => {
  assert.equal(dictationProducedText("draft", "draft"), false);
});

test("a final transcript matching its interim still sends", () => {
  assert.equal(dictationProducedText("", "hello there"), true);
  assert.equal(dictationProducedText("draft", "draft hello there"), true);
});

test("a whitespace-only transcript does not count as text", () => {
  assert.equal(dictationProducedText("draft", "draft  "), false);
  assert.equal(dictationProducedText("", "   "), false);
});

const base = {
  originComposer: "item-1",
  currentComposer: "item-1",
  baseText: "",
  text: "hello there",
};

test("a transcript submits in the composer the send started in", () => {
  assert.equal(shouldSubmitDictation(base), true);
});

test("a thread switch during transcription drops the send", () => {
  assert.equal(
    shouldSubmitDictation({
      ...base,
      currentComposer: "item-2",
      text: "someone else's draft",
    }),
    false,
  );
});

test("hydrating a new chat keeps the pending send alive", () => {
  assert.equal(shouldSubmitDictation(base), true);
});

test("silence in the original composer sends nothing", () => {
  assert.equal(
    shouldSubmitDictation({
      ...base,
      baseText: "draft",
      text: "draft",
    }),
    false,
  );
});

test("text written by hand while recording sends, also when nothing was said", () => {
  assert.equal(
    shouldSubmitDictation({ ...base, baseText: "draft", text: "draft and more" }),
    true,
  );
});

test("a menu insertion alongside a real transcript still sends", () => {
  assert.equal(
    shouldSubmitDictation({ ...base, text: "an inserted prompt hello there" }),
    true,
  );
});

const open = {
  composerDisabled: false,
  uploading: false,
  researchActive: false,
  runActive: false,
  queueDisabled: false,
  hasOverlay: false,
  hasAttachments: false,
  hasPendingAudio: false,
};

test("an idle composer accepts the dictation send", () => {
  assert.equal(dictationSendBlocked(open), false);
});

test("the composer's own unavailable states block regardless of a run", () => {
  assert.equal(dictationSendBlocked({ ...open, composerDisabled: true }), true);
  assert.equal(dictationSendBlocked({ ...open, uploading: true }), true);
  assert.equal(dictationSendBlocked({ ...open, researchActive: true }), true);
});

test("a running response alone does not block", () => {
  assert.equal(dictationSendBlocked({ ...open, runActive: true }), false);
});

test("non-queueable content blocks only while a run is active", () => {
  for (const key of [
    "queueDisabled",
    "hasOverlay",
    "hasAttachments",
    "hasPendingAudio",
  ] as const) {
    assert.equal(dictationSendBlocked({ ...open, [key]: true }), false);
    assert.equal(
      dictationSendBlocked({ ...open, runActive: true, [key]: true }),
      true,
    );
  }
});

test("an attachment completing mid-transcription blocks a queued send", () => {
  assert.equal(
    dictationSendBlocked({
      ...open,
      runActive: true,
      uploading: false,
      hasAttachments: true,
    }),
    true,
  );
});

const enter = {
  key: "Enter",
  shiftKey: false,
  ctrlKey: false,
  metaKey: false,
  altKey: false,
  isComposing: false,
  keyCode: 13,
  repeat: false,
};

test("Enter ends the recording, and a second one sends it", () => {
  assert.equal(dictationKey(enter, "recording"), "stop");
  assert.equal(dictationKey(enter, "transcribing"), "send");
});

test("Shift+Enter ends the recording and sends it at once", () => {
  const event = { ...enter, shiftKey: true };
  assert.equal(dictationKey(event, "recording"), "send");
  assert.equal(dictationKey(event, "transcribing"), "send");
});

test("an Enter that is held down counts once", () => {
  assert.equal(dictationKey({ ...enter, repeat: true }, "recording"), "ignore");
  assert.equal(dictationKey({ ...enter, repeat: true }, "transcribing"), "ignore");
});

test("other keys, other chords and an input method's Enter stay with the message box", () => {
  for (const event of [
    { ...enter, key: "a", keyCode: 65 },
    { ...enter, ctrlKey: true },
    { ...enter, isComposing: true },
    { ...enter, keyCode: 229 },
  ]) {
    assert.equal(dictationKey(event, "recording"), null);
  }
  for (const phase of ["paused", "failed", "ended"] as const) {
    assert.equal(dictationKey(enter, phase), null);
  }
});
