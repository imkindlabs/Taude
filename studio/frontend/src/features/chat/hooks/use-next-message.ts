// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useAui } from "@assistant-ui/react";
import { type KeyboardEvent, useCallback, useEffect, useRef, useState } from "react";
import { authFetch } from "@/features/auth";
import { useChatPreferencesStore } from "../stores/chat-preferences-store";
import { lastWords } from "../utils/last-words";

/** Time for a queued message to go out first. */
const SETTLE_MS = 400;

async function guess(threadId: string, reply: string, thought: string, signal: AbortSignal): Promise<string | null> {
  const response = await authFetch("/api/inference/next-message", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ thread_id: threadId, reply, thought }),
    signal,
  });
  return response.ok ? ((await response.json()) as { text: string | null }).text : null;
}

/** A guess at the user's next message, once an answer has finished and nothing has been typed. */
export function useNextMessage({
  threadId,
  working,
  empty,
}: { threadId: string | null; working: boolean; empty: boolean }): {
  text: string | null;
  take: () => void;
  onKey: (event: KeyboardEvent<HTMLElement>) => void;
} {
  const aui = useAui();
  const on = useChatPreferencesStore((state) => state.suggestNextMessage);
  const [found, setFound] = useState<{ threadId: string; text: string } | null>(null);
  const worked = useRef<string | null>(null);
  const stillEmpty = useRef(empty);
  stillEmpty.current = empty;

  useEffect(() => {
    if (working || !threadId) {
      worked.current = threadId;
      setFound(null);
      return;
    }
    if (!on || worked.current !== threadId) return;
    worked.current = null;
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      const last = aui.thread().getState().messages.at(-1);
      if (!stillEmpty.current || last?.role !== "assistant" || last.status?.type !== "complete") return;
      const { reply, thought } = lastWords(last.content);
      if (!reply) return;
      const text = await guess(threadId, reply, thought, controller.signal).catch(() => null);
      if (text && !controller.signal.aborted) setFound({ threadId, text });
    }, SETTLE_MS);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [aui, on, threadId, working]);

  const text = on && empty && !working && found?.threadId === threadId ? found.text : null;
  const take = useCallback(() => {
    if (!text) return;
    aui.composer().setText(text);
    setFound(null);
  }, [aui, text]);
  const onKey = useCallback(
    (event: KeyboardEvent<HTMLElement>) => {
      if (!text || event.nativeEvent.isComposing) return;
      // The buttons beside the text keep their own keys.
      if (!(event.target instanceof HTMLTextAreaElement)) return;
      if (event.shiftKey || event.ctrlKey || event.altKey || event.metaKey) return;
      if (event.key === "Tab" || event.key === "ArrowRight") {
        event.preventDefault();
        event.stopPropagation();
        take();
      } else if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        setFound(null);
      }
    },
    [take, text],
  );
  return { text, take, onKey };
}
