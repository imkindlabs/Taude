// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import type { DictationProgressState } from "@/features/chat/adapters/dictation-progress";
// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import type { StudioDictationSession } from "@/features/chat/adapters/studio-web-speech-dictation-adapter";
import { useCallback, useSyncExternalStore } from "react";

const NOT_STARTED: DictationProgressState = {
  phase: "recording",
  startedAt: null,
  stoppedAt: null,
  words: "",
};

export function useDictationProgress(session: StudioDictationSession | undefined): DictationProgressState {
  const progress = session?.progress;
  return useSyncExternalStore(
    useCallback((listener) => progress?.subscribe(listener) ?? (() => {}), [progress]),
    () => progress?.get() ?? NOT_STARTED,
  );
}
