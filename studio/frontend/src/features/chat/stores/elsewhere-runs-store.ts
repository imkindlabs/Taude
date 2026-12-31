// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useMemo } from "react";
import { create } from "zustand";
import { useApprovalWaitingStore } from "../utils/approval-waiting";
import { elsewhere, type RunStanding } from "../utils/elsewhere-runs";
import { useChatRuntimeStore } from "./chat-runtime-store";

/** Runs this window does not follow: a phone started them, another window, or this one before a reload. */
export const useElsewhereRunsStore = create<{ runs: Readonly<Record<string, RunStanding>> }>(() => ({ runs: {} }));

export function noteRuns(
  runs: Readonly<Record<string, RunStanding>> | undefined,
  ranHere: Readonly<Record<string, boolean>>,
): void {
  const next = elsewhere(runs ?? {}, ranHere, useChatRuntimeStore.getState().runningByThreadId);
  const now = useElsewhereRunsStore.getState().runs;
  const ids = Object.keys(next);
  if (ids.length === Object.keys(now).length && ids.every((id) => now[id] === next[id])) return;
  useElsewhereRunsStore.setState({ runs: next });
}

/** Every chat the model is at work in, wherever that was started. */
export function useWorkingThreads(): Readonly<Record<string, boolean>> {
  const here = useChatRuntimeStore((s) => s.runningByThreadId);
  const runs = useElsewhereRunsStore((s) => s.runs);
  return useMemo(() => {
    const ids = Object.keys(runs);
    return ids.length === 0 ? here : { ...here, ...Object.fromEntries(ids.map((id) => [id, true])) };
  }, [here, runs]);
}

/** Every chat that waits for Allow or Deny, wherever its turn was started. */
export function useAskingThreads(): ReadonlySet<string> {
  const here = useApprovalWaitingStore((s) => s.threadIds);
  const runs = useElsewhereRunsStore((s) => s.runs);
  return useMemo(() => {
    const asking = Object.keys(runs).filter((id) => runs[id] === "approval");
    return asking.length === 0 ? here : new Set([...here, ...asking]);
  }, [here, runs]);
}
