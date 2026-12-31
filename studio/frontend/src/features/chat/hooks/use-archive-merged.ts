// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect } from "react";
import { usePulls } from "@/features/github/pull-requests";
import { useChatFavoritesStore } from "@/features/library/chats/favorites-store";
import { translate } from "@/i18n";
import { toast } from "@/lib/toast";
import { notifyChatHistoryUpdated } from "../api/chat-api";
import { useChatPreferencesStore } from "../stores/chat-preferences-store";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { updateStoredChatThread } from "../utils/chat-history-storage";
import { sortPulls } from "../utils/pulls-over";

/** Kept over a restart, so one that is merged while Taude is closed counts too. */
const KEY = "taude_waiting_pulls";

function read(): string[] {
  try {
    const saved: unknown = JSON.parse(localStorage.getItem(KEY) ?? "[]");
    return Array.isArray(saved) ? saved.filter((id) => typeof id === "string") : [];
  } catch {
    return [];
  }
}

function write(ids: string[]): void {
  try {
    localStorage.setItem(KEY, JSON.stringify(ids));
  } catch {
    // Without storage it still works for as long as the window is open.
  }
}

/** Archives a chat once its pull request is merged or closed and nobody is in it, if Settings > Code
 *  says so. */
export function useArchiveMerged(pinned: ReadonlySet<string>, openChatId: string | undefined): void {
  const byThread = usePulls((state) => state.byThread);
  const working = useChatRuntimeStore((state) => state.runningByThreadId);
  useEffect(() => {
    if (!byThread) return;
    const { over, waiting } = sortPulls(read(), byThread, (id) => id === openChatId || Boolean(working[id]));
    write(waiting);
    if (!useChatPreferencesStore.getState().archiveAfterPull) return;
    const favorites = useChatFavoritesStore.getState().chatIds;
    for (const id of over) {
      if (!pinned.has(id) && !favorites.includes(id)) void archive(id, byThread[id].title).catch(() => undefined);
    }
  }, [byThread, working, pinned, openChatId]);
}

async function archive(id: string, title: string): Promise<void> {
  const move = async (archived: boolean) => {
    await updateStoredChatThread(id, { archived }, { notify: false });
    notifyChatHistoryUpdated();
  };
  await move(true);
  toast(translate("settings.code.archivedDone", { name: title }), {
    duration: 15_000,
    action: { label: translate("shell.sections.undo"), onClick: () => void move(false).catch(() => undefined) },
  });
}
