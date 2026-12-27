// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { useAuiState } from "@assistant-ui/react";
import { type FC, useEffect, useRef } from "react";
import { create } from "zustand";
import { type NewFrom, type ReadMark, firstNew, markRead } from "./new-replies";

/** How far each chat had been read when it was last left. In memory only, like the unread dots. */
const left = new Map<string, ReadMark>();

const useNewLines = create<{ byThread: Record<string, NewFrom | null> }>(() => ({ byThread: {} }));

function setLine(threadId: string, line: NewFrom | null) {
  if ((useNewLines.getState().byThread[threadId] ?? null) === line) return;
  useNewLines.setState((s) => ({ byThread: { ...s.byThread, [threadId]: line } }));
}

/** Remembers what was read when a chat is left or the window is hidden, and draws the line on the way back. */
export const NewLineKeeper: FC = () => {
  const threadId = useAuiState(({ threadListItem }) => threadListItem.remoteId ?? threadListItem.id);
  const messages = useAuiState(({ thread }) => thread.messages);
  const asked = useAuiState(({ thread }) => {
    for (let i = thread.messages.length - 1; i >= 0; i--) {
      if (thread.messages[i].role === "user") return thread.messages[i].id;
    }
    return undefined;
  });
  const loaded = messages.length > 0;
  const read = useRef(messages);
  const askedBefore = useRef(asked);

  // Answering is having read it. Leaving a chat runs before this, so it still finds that chat's own messages.
  useEffect(() => {
    if (askedBefore.current !== asked && read.current.length > 0 && messages.length > read.current.length) {
      setLine(threadId, null);
    }
    askedBefore.current = asked;
    read.current = messages;
  }, [asked, messages, threadId]);

  useEffect(() => {
    if (!loaded) return;
    const back = () => {
      const mark = left.get(threadId);
      left.delete(threadId);
      setLine(threadId, mark ? firstNew(mark, read.current) : null);
    };
    const away = () => left.set(threadId, markRead(threadId, read.current));
    const onVisibility = () => (document.hidden ? away() : back());
    back();
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      document.removeEventListener("visibilitychange", onVisibility);
      if (!left.has(threadId)) away();
      setLine(threadId, null);
    };
  }, [threadId, loaded]);

  return null;
};

export const NewLine: FC<{ messageId: string; part: number | null | undefined }> = ({ messageId, part }) => {
  const t = useT();
  const here = useNewLines((s) =>
    Object.values(s.byThread).some((line) => line?.messageId === messageId && line.part === part),
  );
  return here ? <div className="new-line">{t("messageActions.newLine")}</div> : null;
};
