// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { SpeechSynthesisAdapter } from "@assistant-ui/react";
import type { ReadingSession } from "./reading-session.ts";

type Spoken = SpeechSynthesisAdapter.Utterance & { reading?: ReadingSession };

let active: Spoken | null = null;
let stopButtons = 0;
const listeners = new Set<() => void>();

function changed(): void {
  for (const listener of [...listeners]) listener();
}

export function stopActiveSpeech(): void {
  const utterance = active;
  active = null;
  utterance?.cancel();
  if (utterance) changed();
}

export function trackedSpeechAdapter(
  adapter: SpeechSynthesisAdapter,
): SpeechSynthesisAdapter {
  return {
    speak: (text) => {
      // Stop first: system voices share one synthesizer, so a later cancel stops both.
      stopActiveSpeech();
      const utterance: Spoken = adapter.speak(text);
      if (utterance.status.type === "ended") return utterance;
      active = utterance;
      utterance.subscribe(() => {
        if (utterance.status.type !== "ended" || active !== utterance) return;
        active = null;
        changed();
      });
      changed();
      return utterance;
    },
  };
}

export function registerStopReadingButton(): () => void {
  stopButtons += 1;
  changed();
  return () => {
    stopButtons -= 1;
    changed();
  };
}

export function subscribeActiveSpeech(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** What is being read, to hold it, move in it or go on with it. */
export function activeReading(): ReadingSession | null {
  return active?.reading ?? null;
}

export function speechNeedsStopButton(): boolean {
  return active !== null && stopButtons === 0;
}
