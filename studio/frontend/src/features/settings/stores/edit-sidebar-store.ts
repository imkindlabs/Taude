// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";

/** `opened` stays true, so the window can animate out after its first use. */
export const useEditSidebarDialog = create<{ open: boolean; opened: boolean; setOpen: (open: boolean) => void }>(
  (set) => ({
    open: false,
    opened: false,
    setOpen: (open) => set((state) => ({ open, opened: state.opened || open })),
  }),
);
