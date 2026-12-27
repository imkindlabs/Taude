// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";

/** A short answer from the model that has just answered this chat. "busy" is worth another try. */
export async function askAboutChat(
  what: "next-message" | "recap",
  threadId: string,
  last: { reply: string; thought: string },
  signal: AbortSignal,
): Promise<{ text: string | null; busy: boolean }> {
  if (!last.reply) return { text: null, busy: false };
  const response = await authFetch(`/api/inference/${what}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ thread_id: threadId, ...last }),
    signal,
  });
  return response.ok ? await response.json() : { text: null, busy: false };
}
