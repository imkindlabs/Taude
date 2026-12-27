// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { persist } from "zustand/middleware";

export interface BookmarkedTurnsState {
  bookmarkedByThread: Record<string, string[]>;
  /** Chats with pins from before the computer kept them: it has not heard of these yet. */
  ownThreads: string[];
  setShared: (threadId: string, messageIds: string[]) => void;
  toggleBookmarkedTurn: (threadId: string, messageId: string) => void;
  forgetThreads: (threadIds: readonly string[]) => void;
  forgetTurns: (threadId: string, messageIds: readonly string[]) => void;
}

export const useBookmarkedTurnsStore = create<BookmarkedTurnsState>()(
  persist(
    (set) => ({
      bookmarkedByThread: {},
      ownThreads: [],
      setShared: (threadId, messageIds) =>
        set((state) => {
          const { [threadId]: before, ...others } = state.bookmarkedByThread;
          const own = state.ownThreads.includes(threadId);
          if (!own && messageIds.join() === (before ?? []).join()) return state;
          return {
            bookmarkedByThread: messageIds.length > 0 ? { ...others, [threadId]: messageIds } : others,
            ownThreads: own ? state.ownThreads.filter((id) => id !== threadId) : state.ownThreads,
          };
        }),
      toggleBookmarkedTurn: (threadId, messageId) =>
        set((state) => {
          const current = state.bookmarkedByThread[threadId] ?? [];
          const next = current.includes(messageId)
            ? current.filter((id) => id !== messageId)
            : [...current, messageId];
          const others = Object.fromEntries(
            Object.entries(state.bookmarkedByThread).filter(
              ([id]) => id !== threadId,
            ),
          );
          return {
            bookmarkedByThread:
              next.length > 0 ? { ...others, [threadId]: next } : others,
          };
        }),
      forgetThreads: (threadIds) =>
        set((state) => {
          if (!threadIds.some((id) => id in state.bookmarkedByThread)) {
            return state;
          }
          const forget = new Set(threadIds);
          return {
            bookmarkedByThread: Object.fromEntries(
              Object.entries(state.bookmarkedByThread).filter(
                ([id]) => !forget.has(id),
              ),
            ),
          };
        }),
      forgetTurns: (threadId, messageIds) =>
        set((state) => {
          const current = state.bookmarkedByThread[threadId];
          if (!current?.some((id) => messageIds.includes(id))) {
            return state;
          }
          const next = current.filter((id) => !messageIds.includes(id));
          const others = Object.fromEntries(
            Object.entries(state.bookmarkedByThread).filter(
              ([id]) => id !== threadId,
            ),
          );
          return {
            bookmarkedByThread:
              next.length > 0 ? { ...others, [threadId]: next } : others,
          };
        }),
    }),
    {
      name: "unsloth_bookmarked_turns",
      merge: (persisted, current) => {
        const before = persisted as Partial<BookmarkedTurnsState> | undefined;
        const pins = before?.bookmarkedByThread;
        const bookmarkedByThread = pins && typeof pins === "object" && !Array.isArray(pins) ? pins : {};
        return { ...current, bookmarkedByThread, ownThreads: before?.ownThreads ?? Object.keys(bookmarkedByThread) };
      },
    },
  ),
);

if (typeof window !== "undefined") {
  window.addEventListener("storage", (event) => {
    // A null key is localStorage.clear().
    const key = useBookmarkedTurnsStore.persist.getOptions().name;
    if (event.key === key || event.key === null) {
      void useBookmarkedTurnsStore.persist.rehydrate();
    }
  });
}
