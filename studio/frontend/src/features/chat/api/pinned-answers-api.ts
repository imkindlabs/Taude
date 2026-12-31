// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";
import { formatApiErrorBody } from "@/lib/format-fastapi-error";

async function ask(threadId: string, init?: RequestInit): Promise<string[]> {
  const response = await authFetch(`/api/chat/threads/${encodeURIComponent(threadId)}/pinned-answers`, init);
  const body: unknown = await response.json().catch(() => null);
  if (!response.ok) throw new Error(formatApiErrorBody(body) ?? `Request failed (${response.status})`);
  return (body as { ids: string[] }).ids;
}

export const loadPinnedAnswers = (threadId: string) => ask(threadId);

/** Says what is pinned after it. */
export const putPinnedAnswers = (threadId: string, ids: readonly string[], pinned: boolean) =>
  ask(threadId, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ ids, pinned }),
  });
