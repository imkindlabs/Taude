// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** An answer for the reader while it is still being written. */

import { stripSearchImageTokens } from "../search-images/search-images.ts";
import { markdownToSpeechText, spokenSoFar } from "../utils/speech-text.ts";
import { lastStep, textParts } from "./final-answer.ts";
import type { LiveText } from "./reading-session.ts";
import { splitIntoSentences } from "./speech-text.ts";

export interface WrittenMessage {
  content: readonly { type: string; text?: string }[];
  /** Nothing more will come. */
  done: boolean;
}

/** Between the steps of a longer task come short notes. Anything longer is taken for the answer itself. */
const NOTE_LETTERS = 280;

/** `message` gives the answer as it is now, or null once it is gone. */
export function liveAnswer(message: () => WrittenMessage | null, asked?: string): LiveText {
  let last: { text: string; done: boolean; sentences: readonly string[] } | null = null;
  let step = -1;
  return {
    asked,
    read: () => {
      const now = message();
      if (!now) return { part: step, sentences: last?.sentences ?? [], done: true };
      step = lastStep(now.content);
      const text = stripSearchImageTokens(textParts(now.content.slice(step + 1)));
      if (last?.text !== text || last.done !== now.done) {
        const note = !now.done && step >= 0 && text.length < NOTE_LETTERS;
        last = {
          text,
          done: now.done,
          sentences: !text.trim() || note ? [] : now.done ? whole(text) : spokenSoFar(text),
        };
      }
      return { part: step, sentences: last.sentences, done: now.done };
    },
  };
}

function whole(text: string): string[] {
  const said = markdownToSpeechText(text);
  return /[\p{L}\p{N}]/u.test(said) ? splitIntoSentences(said) : [];
}
