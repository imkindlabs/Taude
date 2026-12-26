// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** Colours quoted passages through the CSS Custom Highlight API, so the reply itself is never changed. */
const OPEN = "bleep-quote-open";
const QUOTED = "bleep-quote";

type Passages = { open: Range | null; quoted: Range[] };

// The main chat and a side chat each paint their own passages under the same two names.
const byChat = new Map<string, Passages>();

function repaint(): void {
  const registry = globalThis.CSS?.highlights;
  if (!registry || typeof Highlight === "undefined") return;
  const all = [...byChat.values()];
  const set = (name: string, ranges: Range[]) => {
    if (ranges.length === 0) registry.delete(name);
    else registry.set(name, new Highlight(...ranges));
  };
  set(OPEN, all.flatMap((passages) => (passages.open ? [passages.open] : [])));
  set(QUOTED, all.flatMap((passages) => passages.quoted));
}

export function paintPassages(chat: string, passages: Passages): () => void {
  byChat.set(chat, passages);
  repaint();
  return () => {
    if (byChat.get(chat) !== passages) return;
    byChat.delete(chat);
    repaint();
  };
}
