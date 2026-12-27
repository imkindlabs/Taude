// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** The address of one chat, for a note or a task list. It opens that chat and does nothing else. */

const CHAT_ID = /^[A-Za-z0-9_-]{1,128}$/;
const IN_THE_APP = "bleep://chat/";

/** In a browser the page's own address, as the app's would open the app instead. */
export function chatLink(threadId: string, page?: string): string {
  return page ? `${page}/chat?thread=${encodeURIComponent(threadId)}` : IN_THE_APP + threadId;
}

export function parseChatLink(url: string): string | null {
  if (!url.toLowerCase().startsWith(IN_THE_APP)) return null;
  // Windows and browsers may add a slash at the end.
  const id = url.slice(IN_THE_APP.length).replace(/\/$/, "");
  return CHAT_ID.test(id) ? id : null;
}
