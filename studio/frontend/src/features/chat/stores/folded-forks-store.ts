// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { persist } from "zustand/middleware";

/** Chats whose forks are folded away in the sidebar. */
export const useFoldedForks = create<{ folded: string[]; toggle: (chat: string) => void }>()(
  persist(
    (set) => ({
      folded: [],
      toggle: (chat) =>
        set(({ folded }) => ({
          folded: folded.includes(chat) ? folded.filter((id) => id !== chat) : [...folded, chat],
        })),
    }),
    { name: "taude_folded_forks", version: 1 },
  ),
);
