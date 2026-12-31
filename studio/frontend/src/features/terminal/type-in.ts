// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Apart from the terminal itself, which is loaded only once its tab is open. */

import { create } from "zustand";
import { useBrowserStore } from "@/features/browser/store";

export const useTypeIn = create<{ text: string | null }>(() => ({ text: null }));

/** Written at the prompt, not run: Enter is for the person who reads it there. */
export function putInTerminal(command: string): void {
  useTypeIn.setState({ text: command });
  useBrowserStore.getState().openSurface({ surface: "terminal" });
}
