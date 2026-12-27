// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect, useState } from "react";
import { CHAT_HISTORY_UPDATED_EVENT } from "../api/chat-api";
import { sidebarRowQuery } from "../utils/sidebar-row-query";
import type { SidebarItem } from "./use-chat-sidebar-items";
import { fetchSidebarRowPage } from "./use-sidebar-row-pages";

/** The row of a chat that is open though it is in the archive, which no list of the sidebar holds. */
export function useArchivedItem(id: string | undefined): SidebarItem | null {
  const [item, setItem] = useState<SidebarItem | null>(null);
  useEffect(() => {
    setItem(null);
    if (!id) return;
    let live = true;
    const look = () =>
      void fetchSidebarRowPage(sidebarRowQuery({ archived: true, includeIds: [id] }), 1, null)
        .then((page) => live && setItem(page.rows.find((row) => row.id === id) ?? null))
        .catch(() => undefined);
    look();
    window.addEventListener(CHAT_HISTORY_UPDATED_EVENT, look);
    return () => {
      live = false;
      window.removeEventListener(CHAT_HISTORY_UPDATED_EVENT, look);
    };
  }, [id]);
  return item;
}
