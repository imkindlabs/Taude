// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { decideAutoRead, useChatActive } from "@/features/chat";
import { useVoiceSettingsStore } from "@/features/settings";
import { useUnseenScheduledRuns } from "@/features/scheduled-tasks";
import { dictationRecording } from "@/features/chat/adapters/dictation-progress";
import { finalAnswerOf, textParts } from "@/features/chat/voice/final-answer";
import { liveAnswer } from "@/features/chat/voice/live-answer";
import { registerSpeechRouter, speakAutomatically, threadAutoReads } from "@/features/chat/voice/speech-routing";
import {
  type AssistantRuntime,
  useAui,
  useAuiEvent,
  useAuiState,
} from "@assistant-ui/react";
import { type FC, useCallback, useEffect, useRef } from "react";

/** How often an answer is looked at until its first sentence is there. */
const LOOK_MS = 250;

export const AutoReadAloud: FC = () => {
  const aui = useAui();
  // False for the single chat kept mounted behind Compare or off-route.
  const active = useChatActive();
  const pendingRef = useRef(false);
  const lastSpokenRef = useRef<string | null>(null);
  const threadId = useAuiState(({ threadListItem }) => threadListItem.id);
  const remoteId = useAuiState(({ threadListItem }) => threadListItem.remoteId);
  const loading = useAuiState(({ thread }) => thread.isLoading);
  const scheduledPending = useUnseenScheduledRuns((state) => state.pendingReadAloudThreadId);
  const lastId = useAuiState(({ thread }) => thread.messages.at(-1)?.id);
  const lastStatus = useAuiState(
    ({ thread }) => thread.messages.at(-1)?.status?.type,
  );
  // Any way of reading a message, a press or automatic, comes through here.
  useEffect(
    () =>
      registerSpeechRouter((spoken) => {
        const text = finalAnswerOf(aui.thread().getState().messages, spoken);
        return text === null ? null : { text, voice: null };
      }),
    [aui],
  );
  // A character chat can read its replies aloud with the global setting off.
  const autoReads = useCallback(
    () =>
      useVoiceSettingsStore.getState().autoReadAloud ||
      threadAutoReads(aui.threadListItem().getState().id, aui.threadListItem().getState().remoteId),
    [aui],
  );

  // runEnd can fire before the final status lands; the effect below retries then.
  const resolvePending = useCallback(() => {
    if (!pendingRef.current) return;
    const thread = aui.thread();
    const decision = decideAutoRead(thread.getState().messages);
    if (decision.kind === "wait") return;
    pendingRef.current = false;
    if (decision.kind !== "speak" || !active) return;
    if (!autoReads()) return;
    if (lastSpokenRef.current === decision.messageId) return;
    if (dictationRecording()) return;
    lastSpokenRef.current = decision.messageId;
    try {
      speakAutomatically(() => thread.message({ id: decision.messageId }).speak());
    } catch {
      // No speech adapter, or the message is gone.
    }
  }, [aui, active, autoReads]);

  useAuiEvent("thread.runStart", () => {
    pendingRef.current = false;
    if (!autoReads()) return;
    const thread = aui.thread();
    if (!thread.getState().speech) return;
    try {
      thread.stopSpeaking();
    } catch {
      // Already ended.
    }
  });

  // The first whole sentence starts it; the reader follows the rest by itself.
  const running = useAuiState(({ thread }) => thread.isRunning);
  useEffect(() => {
    if (!running || !active) return;
    const look = () => {
      // A character speaks when it is done: who says what is only known then.
      if (!useVoiceSettingsStore.getState().autoReadAloud || dictationRecording()) return;
      const { id, remoteId } = aui.threadListItem().getState();
      if (threadAutoReads(id, remoteId)) return;
      const thread = aui.thread();
      const { messages } = thread.getState();
      const last = messages.at(-1);
      if (last?.role !== "assistant" || last.status?.type !== "running" || lastSpokenRef.current === last.id) return;
      const answer = liveAnswer(() => {
        const message = thread.getState().messages.find((one) => one.id === last.id);
        return message ? { content: message.content, done: message.status?.type !== "running" && message.status?.type !== "requires-action" } : null;
      }, textParts([...messages].reverse().find((one) => one.role === "user")?.content ?? []));
      if (answer.read().sentences.length === 0) return;
      lastSpokenRef.current = last.id;
      try {
        speakAutomatically(() => thread.message({ id: last.id }).speak(), answer);
      } catch {
        // No speech adapter, or the message is gone.
      }
    };
    const timer = setInterval(look, LOOK_MS);
    return () => clearInterval(timer);
  }, [aui, active, running]);

  useAuiEvent("thread.runEnd", () => {
    const status = aui.thread().getState().messages.at(-1)?.status;
    // Who stops the answer wants quiet, not the rest of what was written.
    if (status?.type === "incomplete" && status.reason === "cancelled" && aui.thread().getState().speech) {
      aui.thread().stopSpeaking();
    }
    pendingRef.current = true;
    resolvePending();
  });

  useEffect(() => {
    resolvePending();
  }, [lastId, lastStatus, resolvePending]);

  useEffect(() => {
    if (!active || loading || !remoteId || scheduledPending !== remoteId) return;
    const thread = aui.thread();
    const state = thread.getState();
    // A new runtime starts empty before its history adapter enters the loading state.
    if (state.messages.length === 0) return;
    const decision = decideAutoRead(state.messages);
    if (decision.kind === "wait") return;
    if (!useUnseenScheduledRuns.getState().takeReadAloud(remoteId)) return;
    const { ttsEnabled, autoReadAloud } = useVoiceSettingsStore.getState();
    const source = state.messages.at(-1)?.metadata?.custom?.scheduledTask as
      | { taskId?: unknown; runId?: unknown }
      | undefined;
    if (
      !ttsEnabled ||
      !autoReadAloud ||
      dictationRecording() ||
      state.speech ||
      decision.kind !== "speak" ||
      typeof source?.taskId !== "string" ||
      typeof source?.runId !== "string" ||
      lastSpokenRef.current === decision.messageId
    ) {
      return;
    }
    lastSpokenRef.current = decision.messageId;
    try {
      speakAutomatically(() => thread.message({ id: decision.messageId }).speak());
    } catch {
      // Keep the manual Read aloud action available when speech cannot start.
    }
  }, [active, aui, lastId, lastStatus, loading, remoteId, scheduledPending]);

  // The old thread's runtime stays alive, so its playback would overlap the next chat's.
  useEffect(() => {
    let bound: ReturnType<AssistantRuntime["threads"]["getById"]> | null = null;
    try {
      bound =
        aui
          .threads()
          .__internal_getAssistantRuntime?.()
          ?.threads.getById(threadId) ?? null;
    } catch {
      bound = null;
    }
    return () => {
      pendingRef.current = false;
      const spoken = lastSpokenRef.current;
      if (!bound || !spoken) return;
      try {
        if (bound.getState().speech?.messageId === spoken) bound.stopSpeaking();
      } catch {
        // Thread removed or already ended.
      }
    };
  }, [aui, threadId]);

  return null;
};
