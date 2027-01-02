// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Marks the sentence that is being read, through the CSS Custom Highlight API: the reply itself is never changed. */
const NAME = "taude-read";

/** Buttons, code and what a screen reader skips are not read either. */
const SILENT = 'pre, button, table, [aria-hidden="true"], [data-slot="tool-call"]';
const LETTER = /[\p{L}\p{N}]/u;
/** Enough letters to know one sentence from the next. */
const ENOUGH = 18;

export interface Letters {
  /** Every letter and digit, without what stands between them: the voice gets its text cleaned. */
  text: string;
  places: { node: Text; offset: number }[];
}

export function lettersIn(words: Iterable<Text>): Letters {
  const letters: Letters = { text: "", places: [] };
  for (const node of words) {
    for (let offset = 0; offset < node.data.length; offset++) {
      const letter = node.data[offset];
      if (!LETTER.test(letter)) continue;
      // Some capitals become two letters, which would move every place after them.
      const small = letter.toLowerCase();
      letters.text += small.length === 1 ? small : letter;
      letters.places.push({ node, offset });
    }
  }
  return letters;
}

/** Where `sentence` stands, looked for from `from` on. Some of it may have been said as words, so its ends are enough. */
export function placeOf(letters: Letters, sentence: string, from: number): { start: number; end: number } | null {
  const words = sentence
    // "cart dot js" is written cart.js.
    .replace(/ dot (?=[a-z]{2,5}\b)/g, ".")
    .split(/\s+/)
    .map((word) => lettersIn([{ data: word } as Text]).text);
  const said = words.join("");
  if (!said) return null;
  const find = (part: string, after: number) => letters.text.indexOf(part, after);
  for (const after of from > 0 ? [from, 0] : [0]) {
    const whole = find(said, after);
    if (whole >= 0) return { start: whole, end: whole + said.length };
  }
  if (said.length < ENOUGH * 2) return null;
  // What is said otherwise may stand right at an end: then the mark begins or ends a few words further in.
  const some = Math.ceil(words.length / 3);
  let start = -1;
  for (let skip = 0; start < 0 && skip < some; skip++) start = find(words.slice(skip).join("").slice(0, ENOUGH), from);
  let end = -1;
  for (let skip = 0; start >= 0 && end < 0 && skip < some; skip++) end = find(words.slice(0, words.length - skip).join("").slice(-ENOUGH), start);
  return end < 0 || end - start > said.length * 2 ? null : { start, end: end + ENOUGH };
}

function textsOf(message: Element): Text[] {
  const walker = document.createTreeWalker(message, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, {
    acceptNode: (node) =>
      node instanceof Element
        ? node.matches(SILENT)
          ? NodeFilter.FILTER_REJECT
          : NodeFilter.FILTER_SKIP
        : NodeFilter.FILTER_ACCEPT,
  });
  const found: Text[] = [];
  while (walker.nextNode()) found.push(walker.currentNode as Text);
  return found;
}

/** Keeps the mark on the sentence last given to it. */
export function readingMark(): { show: (messageId: string, sentence: string | null) => void; clear: () => void } {
  let shown = "";
  let last: Range | null = null;
  let from = 0;
  const clear = () => {
    shown = "";
    last = null;
    globalThis.CSS?.highlights?.delete(NAME);
  };
  return {
    clear,
    show: (messageId, sentence) => {
      const registry = globalThis.CSS?.highlights;
      if (!registry || typeof Highlight === "undefined") return;
      if (!sentence) return clear();
      const key = `${messageId}\n${sentence}`;
      // A reply that is still being written replaces its text nodes as it grows.
      if (key === shown && (!last || (last.startContainer.isConnected && !last.collapsed))) return;
      const row = document.querySelector(`[data-message-id="${CSS.escape(messageId)}"]`);
      if (!row) return clear();
      const letters = lettersIn(textsOf(row));
      const place = placeOf(letters, sentence, key === shown ? 0 : from);
      shown = key;
      last = null;
      if (!place) {
        registry.delete(NAME);
        return;
      }
      from = place.end;
      const start = letters.places[place.start];
      const end = letters.places[place.end - 1];
      last = new Range();
      last.setStart(start.node, start.offset);
      // With the full stop or bracket right after it.
      const closing = /^[^\s\p{L}\p{N}]*/u.exec(end.node.data.slice(end.offset + 1))?.[0].length ?? 0;
      last.setEnd(end.node, end.offset + 1 + closing);
      registry.set(NAME, new Highlight(last));
    },
  };
}
