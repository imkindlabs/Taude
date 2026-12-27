// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useAui } from "@assistant-ui/react";
import { useCallback, useEffect, useId, useSyncExternalStore } from "react";
import { isFirstInLine, lineUp, onLineChange } from "./answer-line";

/** With several questions open the keys answer one at a time, and only that one shows them. */
export function useAnswerTurn(group: string, ready: boolean): boolean {
  const token = useId();
  useEffect(() => (ready ? lineUp(token, group) : undefined), [token, group, ready]);
  return useSyncExternalStore(onLineChange, () => ready && isFirstInLine(token, group));
}

const nothing = () => {};

/**
 * Whether the chat's message box is empty, asked now and followed while `watched`. Straight from the
 * runtime: a message row is not told about typing (row-notification-gate), so its state would be old.
 */
export function useEmptyDraft(watched: boolean): { empty: boolean; emptyNow: () => boolean } {
  const aui = useAui();
  const emptyNow = useCallback(() => {
    // Comparing two models has one box for both chats, which neither chat's own draft knows about.
    const field = document.activeElement;
    if (field instanceof HTMLTextAreaElement && field.value.trim() !== "") return false;
    const draft = aui.thread().__internal_getRuntime?.().composer.getState();
    return !draft || (draft.text.trim() === "" && draft.attachments.length === 0);
  }, [aui]);
  const follow = useCallback(
    (listener: () => void) =>
      (watched && aui.thread().__internal_getRuntime?.().composer.subscribe(listener)) || nothing,
    [aui, watched],
  );
  return { empty: useSyncExternalStore(follow, emptyNow), emptyNow };
}
