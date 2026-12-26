// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";

import type { QuoteParts } from "./quote-prompt";

export type SelectionQuote = QuoteParts & {
  id: string;
  /** Its reply is being written for the first time: not above the message yet, and Escape drops it. */
  fresh?: boolean;
};

type QuoteEditor = { threadKey: string; id: string; speak?: boolean };

type SelectionQuotesState = {
  // Thread list item id: stable when a new chat is first saved.
  byThread: Record<string, SelectionQuote[]>;
  editing: QuoteEditor | null;
  add: (threadKey: string, text: string, range: Range | null, fresh?: boolean) => string;
  setComment: (threadKey: string, id: string, comment: string) => void;
  remove: (threadKey: string, id: string) => void;
  clear: (threadKey: string) => void;
  openEditor: (editor: QuoteEditor | null) => void;
};

// DOM ranges stay out of the store; the length spots one React re-rendered under.
const liveRanges = new Map<string, { range: Range; length: number }>();

export function liveQuoteRange(id: string): Range | null {
  const entry = liveRanges.get(id);
  if (!entry) {
    return null;
  }
  const { range, length } = entry;
  if (range.collapsed || !range.startContainer.isConnected) {
    return null;
  }
  return range.toString().length === length ? range : null;
}

export const EMPTY_QUOTES: readonly SelectionQuote[] = Object.freeze([]);

/** The passages that go with the next message; the one still being written joins them once it is done. */
export function settledQuotes(quotes: readonly SelectionQuote[] | undefined): readonly SelectionQuote[] {
  if (!quotes?.length) return EMPTY_QUOTES;
  return quotes.some((quote) => quote.fresh) ? quotes.filter((quote) => !quote.fresh) : quotes;
}

let nextId = 0;

export const useSelectionQuotes = create<SelectionQuotesState>((set) => ({
  byThread: {},
  editing: null,
  add: (threadKey, text, range, fresh = false) => {
    nextId += 1;
    const id = `quote-${Date.now().toString(36)}-${nextId}`;
    if (range) {
      liveRanges.set(id, { range, length: range.toString().length });
    }
    set((state) => ({
      byThread: {
        ...state.byThread,
        [threadKey]: [
          ...(state.byThread[threadKey] ?? []),
          { id, text, comment: "", ...(fresh && { fresh }) },
        ],
      },
    }));
    return id;
  },
  setComment: (threadKey, id, comment) =>
    set((state) => ({
      byThread: {
        ...state.byThread,
        [threadKey]: (state.byThread[threadKey] ?? []).map((quote) =>
          quote.id === id ? { ...quote, comment: comment.trim() } : quote,
        ),
      },
    })),
  remove: (threadKey, id) => {
    liveRanges.delete(id);
    set((state) => ({
      byThread: {
        ...state.byThread,
        [threadKey]: (state.byThread[threadKey] ?? []).filter(
          (quote) => quote.id !== id,
        ),
      },
      editing: state.editing?.id === id ? null : state.editing,
    }));
  },
  clear: (threadKey) =>
    set((state) => {
      for (const quote of state.byThread[threadKey] ?? []) {
        liveRanges.delete(quote.id);
      }
      const { [threadKey]: _cleared, ...rest } = state.byThread;
      return {
        byThread: rest,
        editing: state.editing?.threadKey === threadKey ? null : state.editing,
      };
    }),
  openEditor: (editing) =>
    set((state) => {
      const closing = state.editing;
      const list = closing ? state.byThread[closing.threadKey] : undefined;
      if (!closing || !list?.some((quote) => quote.fresh && quote.id !== editing?.id)) return { editing };
      const settled = list.map(({ fresh, ...quote }) => (fresh && quote.id === editing?.id ? { ...quote, fresh } : quote));
      return { editing, byThread: { ...state.byThread, [closing.threadKey]: settled } };
    }),
}));
