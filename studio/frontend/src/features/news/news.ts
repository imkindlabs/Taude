// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";

/** The one thing the sidebar tells about after an update. For the next one, change the name here, the sentence
 *  `shell.news.text`, and in news-card.tsx the picture and where it leads. Never more than one at a time. */
export const NEWS = "phone-by-number";

const KEY = "taude_news_seen";

function read(): string | null {
  try {
    return localStorage.getItem(KEY);
  } catch {
    // Without a memory it would come back at every start.
    return NEWS;
  }
}

export const useNewsStore = create<{ seen: string | null }>()(() => ({ seen: read() }));

/** For good: also what somebody gets who starts for the first time, to whom everything is new. */
export function noteNewsSeen(): void {
  useNewsStore.setState({ seen: NEWS });
  try {
    localStorage.setItem(KEY, NEWS);
  } catch {
    // Gone until the next start.
  }
}
