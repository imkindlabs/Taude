// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { modelDisplayName } from "@/features/hub/lib/model-identity";
import { create } from "zustand";

/** The model a sent message waits for. Its answer says so: a notice would cover the question. */
type ModelWait = {
  /** Null while a new chat has no id yet. */
  threadId: string | null;
  model: string;
  /** The download it waits for, when the model is not here yet. */
  jobKey: string | null;
};

export const useModelWait = create<{ wait: ModelWait | null }>(() => ({ wait: null }));

export function showModelWait(threadId: string | null | undefined, model: string, jobKey: string | null = null): void {
  useModelWait.setState({
    wait: { threadId: threadId ?? null, model: modelDisplayName(model).replace(/-GGUF$/i, ""), jobKey },
  });
}

export function endModelWait(): void {
  useModelWait.setState({ wait: null });
}
