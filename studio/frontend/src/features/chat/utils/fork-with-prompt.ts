// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";

/** What was in the message box, on its way to the fork it is sent in. */
export interface CarriedPrompt {
  threadId: string;
  text: string;
  files: File[];
}

export const useCarriedPrompt = create<{
  carried: CarriedPrompt | null;
  carry: (prompt: CarriedPrompt) => void;
  /** Once only: the chat it was meant for takes it. */
  take: (threadId: string) => CarriedPrompt | null;
}>((set, get) => ({
  carried: null,
  carry: (carried) => set({ carried }),
  take: (threadId) => {
    const { carried } = get();
    if (carried?.threadId !== threadId) return null;
    set({ carried: null });
    return carried;
  },
}));

/** The message a fork goes on from: the newest one, or, while a reply is written, the last one before
 *  the question it answers. */
export function forkPoint(messages: readonly { id: string; role: string }[], running: boolean): string | undefined {
  if (!running) return messages.at(-1)?.id;
  for (let at = messages.length - 1; at > 0; at -= 1) {
    if (messages[at].role === "user") return messages[at - 1].id;
  }
  return undefined;
}
