// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { ThreadRecord } from "../types";

const claimed = new Set<string>();

/** Once per untitled fork per page; forks open as "regular", so assistant-ui never names them. */
export function claimUntitledForkTitle(
  record:
    | Pick<ThreadRecord, "id" | "title" | "forkedFromThreadId">
    | null
    | undefined,
): boolean {
  if (
    !record?.forkedFromThreadId ||
    record.title !== "New Chat" ||
    claimed.has(record.id)
  ) {
    return false;
  }
  claimed.add(record.id);
  return true;
}

interface ThreadItemTitleState {
  status?: string;
  remoteId?: string;
  title?: string;
}

const untitledAtRunStart = new Set<string>();

export function isUntitled(title: string | undefined): boolean {
  return !title || title === "New Chat";
}

/** What a chat is called while its first answer is still going, by its saved id. */
const firstNames = new Map<string, string>();

export function noteFirstName(remoteId: string, title: string): void {
  firstNames.set(remoteId, title);
}

export function forgetFirstName(remoteId: string): void {
  firstNames.delete(remoteId);
}

/** It still has that name: nobody gave it another one meanwhile. */
export function hasFirstName(remoteId: string | undefined, title: string | undefined): boolean {
  return Boolean(remoteId && title) && firstNames.get(remoteId as string) === title;
}

/** A chat created before its first send (files, queued send) opens as "regular", so assistant-ui never names it. */
export function noteRunStartTitle(
  threadId: string,
  item: ThreadItemTitleState,
): void {
  if (item.remoteId && isUntitled(item.title)) untitledAtRunStart.add(threadId);
  else untitledAtRunStart.delete(threadId);
}

export function claimUntitledRunTitle(
  threadId: string,
  item: ThreadItemTitleState,
): boolean {
  return (
    untitledAtRunStart.delete(threadId) &&
    item.status === "regular" &&
    Boolean(item.remoteId) &&
    (isUntitled(item.title) || hasFirstName(item.remoteId, item.title))
  );
}
