// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import { dictationStarting } from "@/features/chat/adapters/dictation-progress";
// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import type { StudioDictationSession } from "@/features/chat/adapters/studio-web-speech-dictation-adapter";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import type { ReactElement } from "react";
import { useDictationProgress } from "./use-dictation-progress";

/** What is being said now, lighter than the text it will join. In an empty message box it stands on
 *  the first line, where the typed text would. */
export function DictationWords({
  session,
  empty,
}: { session: StudioDictationSession | undefined; empty: boolean }): ReactElement | null {
  const t = useT();
  const state = useDictationProgress(session);
  const listening = empty && state.phase === "recording" && !dictationStarting(state);
  const text = state.words || (listening ? t("chatComposer.quoteNote.listening") : "");
  if (!text) return null;
  return (
    <p dir="auto" data-over={empty ? "true" : undefined} className="unsloth-dictation-words">
      {text}
    </p>
  );
}
