// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";

/** The project whose files the chat on screen works with, and how often it may have changed them. */
export const useFilesProject = create<{ projectId: string | null; turns: number }>(() => ({
  projectId: null,
  turns: 0,
}));
