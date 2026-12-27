// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect } from "react";
import { useChatFavoritesStore } from "@/features/library/chats/favorites-store";
import { translate } from "@/i18n";
import { toast } from "@/lib/toast";
import { archiveUnusedChats, notifyChatHistoryUpdated } from "../api/chat-api";
import { useChatPreferencesStore } from "../stores/chat-preferences-store";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { updateStoredChatThread } from "../utils/chat-history-storage";

const FIRST_LOOK_MS = 3_000;
const LOOK_EVERY_MS = 6 * 60 * 60 * 1000;

/** Archives chats that sat unused as long as Settings > Data says, and offers them back. */
export function useArchiveUnused(openChatId: string | undefined): void {
  const days = useChatPreferencesStore((state) => state.archiveUnusedDays);
  useEffect(() => {
    if (days === 0) return;
    const look = () => void archive(days).catch(() => undefined);
    const first = setTimeout(look, FIRST_LOOK_MS);
    const every = setInterval(look, LOOK_EVERY_MS);
    return () => {
      clearTimeout(first);
      clearInterval(every);
    };
  }, [days]);

  useEffect(() => {
    open = openChatId;
  }, [openChatId]);
}

let open: string | undefined;

async function archive(days: number): Promise<void> {
  const keep = [
    ...useChatFavoritesStore.getState().chatIds,
    ...[open, useChatRuntimeStore.getState().activeThreadId].filter((id) => id != null),
  ];
  const ids = await archiveUnusedChats(days, keep);
  if (ids.length === 0) return;
  notifyChatHistoryUpdated();
  toast(translate("settings.data.archiveUnusedDone", { count: ids.length }), {
    // Nobody pressed anything just now, so it takes longer to be noticed.
    duration: 15_000,
    action: { label: translate("shell.sections.undo"), onClick: () => void bringBack(ids) },
  });
}

async function bringBack(ids: string[]): Promise<void> {
  // One failing does not keep the rest away; those stay in the archive, where they can be found.
  await Promise.allSettled(ids.map((id) => updateStoredChatThread(id, { archived: false }, { notify: false })));
  notifyChatHistoryUpdated();
}
