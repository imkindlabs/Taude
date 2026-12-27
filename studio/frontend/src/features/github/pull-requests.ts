// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { authFetch } from "@/features/auth";
import { gitRequest } from "@/features/chat/api/project-git-api";
import { useGitHub } from "./github-store";

export type PullState = "open" | "draft" | "merged" | "closed";

export interface Pull {
  repository: string;
  number: number;
  title: string;
  state: PullState;
  url: string;
  head?: string;
  base?: string;
  sha?: string;
  added?: number;
  removed?: number;
  /** How its automatic checks stand; nothing without any, or where this sign-in may not see them. */
  checks?: "failed" | "running" | "passed";
  /** It cannot be merged as it is: the same lines changed on both sides. */
  conflicts?: boolean;
}

/** What the work on a branch comes to, and what can be done with it. */
export interface Work {
  repo: boolean;
  branch?: string;
  base?: string;
  repository?: string;
  head?: string;
  added?: number;
  removed?: number;
  /** Files not committed yet. They stay on this computer. */
  changed?: number;
  pull?: Pull;
  ready?: { title: string; text: string; url: string; sends: boolean };
  why?: "no_github" | "main" | "nothing_saved" | "not_connected";
}

export const isLive = (pull: Pull) => pull.state === "open" || pull.state === "draft";

/** The pull request each chat's work went into; null until the server has said. */
export const usePulls = create<{ byThread: Readonly<Record<string, Pull>> | null }>(() => ({ byThread: null }));

export const usePullOf = (threadId: string | null | undefined): Pull | undefined =>
  usePulls((state) => (threadId ? state.byThread?.[threadId] : undefined));

const LOOK_AGAIN_MS = 5 * 60_000;
let counted: number | undefined;
let lookedAt = 0;

/** `ended`: a chat whose turn just ended, in which the model may have opened one. */
export async function loadPulls(ended?: string): Promise<void> {
  lookedAt = Date.now();
  const response = await authFetch(`/api/chat/pulls${ended ? `?ended=${encodeURIComponent(ended)}` : ""}`);
  if (response.ok) usePulls.setState({ byThread: await response.json() });
}

/** The server counts changes; an older one says nothing. Open ones are asked about now and then, as
 *  GitHub does not tell when somebody merges. */
export function notePulls(count: number | undefined): void {
  if (count === undefined) return;
  const old = Date.now() - lookedAt > LOOK_AGAIN_MS && Object.values(usePulls.getState().byThread ?? {}).some(isLive);
  if (count === counted && !old) return;
  counted = count;
  void loadPulls().catch(() => undefined);
}

export function noteTurnEnded(threadId: string): void {
  // Not asked yet counts as maybe: the server knows whether an account is connected.
  if (useGitHub.getState().status?.connected !== false) void loadPulls(threadId).catch(() => undefined);
}

export const lookAtWork = (projectId: string, threadId: string | null, signal?: AbortSignal) =>
  gitRequest<Work>(projectId, `/pull-request${threadId ? `?thread_id=${encodeURIComponent(threadId)}` : ""}`, { signal });

export async function openPull(
  projectId: string,
  body: { title: string; text: string; base: string; head: string; url: string; draft: boolean; thread_id: string | null },
): Promise<Pull> {
  const pull = await gitRequest<Pull>(projectId, "/pull-request", { body });
  void loadPulls().catch(() => undefined);
  return pull;
}

export async function mergePull(projectId: string, pull: Pull, method: "merge" | "squash"): Promise<Pull> {
  const { repository, number, sha } = pull;
  const merged = await gitRequest<Pull>(projectId, "/pull-request/merge", { body: { repository, number, sha, method } });
  void loadPulls().catch(() => undefined);
  return merged;
}

interface Asked {
  projectId: string;
  threadId: string | null;
  /** GitHub's own page for a new one, for when no account is connected here. */
  page?: string | null;
}

export const usePullDialog = create<{ asked: Asked | null }>(() => ({ asked: null }));
export const openPullDialog = (asked: Asked) => usePullDialog.setState({ asked });
export const closePullDialog = () => usePullDialog.setState({ asked: null });
