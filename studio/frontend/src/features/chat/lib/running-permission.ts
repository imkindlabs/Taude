// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth/api";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";

/** The answers that run from here, by the id each was asked with, and the chat each belongs to. */
const running = new Map<string, () => string>();

/** Keeps the answer's permission in step with the one shown under its chat; call what it returns when it ends. */
export function followPermission(cancelId: string, chat: () => string): () => void {
  running.set(cancelId, chat);
  return () => running.delete(cancelId);
}

// A choice somebody made: opening another chat brings its own permission without one.
useChatRuntimeStore.subscribe((state, before) => {
  if (
    state.chatPermissionChoiceVersion === before.chatPermissionChoiceVersion ||
    state.permissionMode === before.permissionMode
  ) {
    return;
  }
  // A first message runs under "__default" until its chat is saved.
  const shown = state.activeThreadId ?? "__default";
  for (const [cancelId, chat] of running) {
    if (chat() !== shown) continue;
    void authFetch("/api/inference/tool-permission", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ cancel_id: cancelId, permission_mode: state.permissionMode }),
    })
      .then((answer) => answer.text())
      .catch(() => {});
  }
});
