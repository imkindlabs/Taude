// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect } from "react";
import { translate } from "@/i18n";
import "@/i18n/en/surfaces";
import { toast } from "@/lib/toast";
import { loadPinnedAnswers, putPinnedAnswers } from "../api/pinned-answers-api";
import { useBookmarkedTurnsStore } from "../stores/bookmarked-turns-store";

/** Pinned in this window at once, and kept on the computer, so a phone shows it too. */
export async function togglePinnedAnswer(threadId: string, messageId: string): Promise<void> {
  const { toggleBookmarkedTurn, setShared } = useBookmarkedTurnsStore.getState();
  toggleBookmarkedTurn(threadId, messageId);
  const pinned = useBookmarkedTurnsStore.getState().bookmarkedByThread[threadId]?.includes(messageId) ?? false;
  try {
    setShared(threadId, await putPinnedAnswers(threadId, [messageId], pinned));
  } catch {
    toggleBookmarkedTurn(threadId, messageId);
    toast.error(translate("messageActions.toast.pinFailed"));
  }
}

async function refresh(threadId: string): Promise<void> {
  const { bookmarkedByThread, ownThreads, setShared } = useBookmarkedTurnsStore.getState();
  const own = ownThreads.includes(threadId) ? bookmarkedByThread[threadId] : undefined;
  setShared(threadId, own?.length ? await putPinnedAnswers(threadId, own, true) : await loadPinnedAnswers(threadId));
}

/** What is pinned in the open chat, also from a phone or another window. */
export function usePinnedAnswers(threadId: string | undefined): void {
  useEffect(() => {
    if (!threadId) return;
    // Not reached: what this window knows stays, and the next look brings the rest.
    const look = () => void refresh(threadId).catch(() => undefined);
    look();
    window.addEventListener("focus", look);
    return () => window.removeEventListener("focus", look);
  }, [threadId]);
}
