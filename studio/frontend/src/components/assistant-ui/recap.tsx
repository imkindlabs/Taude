// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useAui, useAuiState } from "@assistant-ui/react";
import { type FC, useEffect } from "react";
import { create } from "zustand";
import { askAboutChat } from "@/features/chat/api/last-turn-api";
import { useChatPreferencesStore } from "@/features/chat/stores/chat-preferences-store";
import { lastWords } from "@/features/chat/utils/last-words";
import { answerToRecap, awayIn } from "@/features/chat/utils/recap";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";

/** By answer, in memory only. Null for one that was asked about and gave nothing. */
const useRecaps = create<{ byMessage: Record<string, string | null> }>(() => ({ byMessage: {} }));

/** Time for a queued message, and for the guess at the next one. */
const SETTLE_MS = 5_000;
const BUSY_MS = 60_000;

let seen = Date.now();
const SIGNS = ["pointermove", "pointerdown", "keydown", "wheel", "focus"] as const;

function watchForUser(): () => void {
  const note = () => {
    seen = Date.now();
  };
  note();
  for (const sign of SIGNS) window.addEventListener(sign, note, { passive: true, capture: true });
  return () => {
    for (const sign of SIGNS) window.removeEventListener(sign, note, { capture: true });
  };
}

/** Asks for the reminder while the user is away, when the model has nothing else to do. */
export const RecapKeeper: FC = () => {
  const aui = useAui();
  const on = useChatPreferencesStore((state) => state.recapWhenBack);
  const threadId = useAuiState(({ threadListItem }) => threadListItem.remoteId);
  const answer = useAuiState(({ thread }) => (thread.isRunning ? null : answerToRecap(thread.messages)));

  useEffect(watchForUser, []);

  useEffect(() => {
    if (!on || !threadId || !answer || answer in useRecaps.getState().byMessage) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    const look = async () => {
      const wait = awayIn(seen, Date.now());
      if (wait > 0) {
        timer = setTimeout(look, wait);
        return;
      }
      const last = aui.thread().getState().messages.at(-1);
      if (last?.id !== answer) return;
      const said = await askAboutChat("recap", threadId, lastWords(last.content), controller.signal).catch(() => null);
      if (controller.signal.aborted) return;
      if (said?.busy) {
        timer = setTimeout(look, BUSY_MS);
        return;
      }
      useRecaps.setState((state) => ({ byMessage: { ...state.byMessage, [answer]: said?.text ?? null } }));
    };
    timer = setTimeout(look, Math.max(SETTLE_MS, awayIn(seen, Date.now())));
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [answer, aui, on, threadId]);

  return null;
};

/** Where the chat stands, under its last answer until the next message. */
export const Recap: FC<{ messageId: string }> = ({ messageId }) => {
  const t = useT();
  const on = useChatPreferencesStore((state) => state.recapWhenBack);
  const text = useRecaps((state) => state.byMessage[messageId]);
  const last = useAuiState(({ thread }) => !thread.isRunning && thread.messages.at(-1)?.id === messageId);
  if (!on || !text || !last) return null;
  return (
    <p className="aui-recap mt-3 border-s-2 ps-3 text-ui-13p5 text-muted-foreground leading-relaxed" dir="auto">
      <span className="me-2 font-medium text-foreground">{t("messageActions.recap")}</span>
      {text}
    </p>
  );
};
