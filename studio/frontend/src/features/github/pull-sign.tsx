// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { GitMergeIcon, GitPullRequestIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import type { ReactElement, ReactNode } from "react";
import { cn } from "@/lib/utils";
import type { PullState } from "./pull-requests";

/** GitHub's own colours, which people who use it read without the word. */
export const PULL_COLOR: Record<PullState, string> = {
  open: "text-emerald-700 dark:text-emerald-400",
  draft: "text-muted-foreground",
  merged: "text-violet-700 dark:text-violet-400",
  closed: "text-destructive",
};

export function PullSign({ state, className }: { state: PullState; className?: string }): ReactElement {
  return (
    <HugeiconsIcon
      icon={state === "merged" ? GitMergeIcon : GitPullRequestIcon}
      strokeWidth={1.75}
      aria-hidden={true}
      className={cn("shrink-0", PULL_COLOR[state], className)}
    />
  );
}

export function PullLines({ added, removed }: { added?: number | null; removed?: number | null }): ReactNode {
  if (!added && !removed) return null;
  return (
    <span dir="ltr" className="shrink-0 font-mono text-xs tabular-nums">
      <span className={PULL_COLOR.open}>+{added ?? 0}</span> <span className="text-destructive">−{removed ?? 0}</span>
    </span>
  );
}
