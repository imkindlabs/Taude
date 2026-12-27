// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import {
  CircleCheckIcon,
  CircleDashedIcon,
  CircleXIcon,
  GitMergeConflictIcon,
  GitMergeIcon,
  GitPullRequestClosedIcon,
  GitPullRequestDraftIcon,
  GitPullRequestIcon,
  type LucideIcon,
} from "lucide-react";
import type { ReactElement, ReactNode } from "react";
import { type TranslationKey, useT } from "@/i18n";
import { cn } from "@/lib/utils";
import type { Pull, PullState } from "./pull-requests";

/** GitHub's own colours, which people who use it read without the word. */
export const PULL_COLOR: Record<PullState, string> = {
  open: "text-emerald-700 dark:text-emerald-400",
  draft: "text-muted-foreground",
  merged: "text-violet-700 dark:text-violet-400",
  closed: "text-destructive",
};
const CONFLICT_COLOR = "text-amber-700 dark:text-amber-400";

const SIGNS: Record<PullState, LucideIcon> = {
  open: GitPullRequestIcon,
  draft: GitPullRequestDraftIcon,
  merged: GitMergeIcon,
  closed: GitPullRequestClosedIcon,
};

type Standing = Pick<Pull, "state" | "checks" | "conflicts">;

/** How a pull request stands, as GitHub draws it. One that cannot be merged says so first. */
export function PullSign({ pull, className }: { pull: Standing; className?: string }): ReactElement {
  const Sign = pull.conflicts ? GitMergeConflictIcon : SIGNS[pull.state];
  return (
    <Sign
      strokeWidth={1.75}
      aria-hidden={true}
      className={cn("shrink-0", pull.conflicts ? CONFLICT_COLOR : PULL_COLOR[pull.state], className)}
    />
  );
}

/** Beside the sign in a list: only what needs somebody. */
export function PullFailed({ pull, className }: { pull: Standing; className?: string }): ReactNode {
  return pull.checks === "failed" ? (
    <CircleXIcon strokeWidth={1.75} aria-hidden={true} className={cn("shrink-0 text-destructive", className)} />
  ) : null;
}

const CHECKS: Record<NonNullable<Pull["checks"]>, [LucideIcon, string, TranslationKey]> = {
  failed: [CircleXIcon, "text-destructive", "shell.pull.checksFailed"],
  running: [CircleDashedIcon, "text-muted-foreground", "shell.pull.checksRunning"],
  passed: [CircleCheckIcon, PULL_COLOR.open, "shell.pull.checksPassed"],
};

/** What is wrong with it, for somebody who hears the list. */
export function pullTrouble(pull: Pull, t: ReturnType<typeof useT>): string[] {
  return [
    ...(pull.conflicts ? [t("shell.pull.conflicts", { base: pull.base ?? "main" })] : []),
    ...(pull.checks === "failed" ? [t("shell.pull.checksFailed")] : []),
  ];
}

/** Its automatic checks and conflicts in words; nothing when there is nothing to say. */
export function PullHealth({ pull, className }: { pull: Pull; className?: string }): ReactNode {
  const t = useT();
  const lines: [LucideIcon, string, string][] = [];
  if (pull.conflicts) {
    lines.push([GitMergeConflictIcon, CONFLICT_COLOR, t("shell.pull.conflicts", { base: pull.base ?? "main" })]);
  }
  if (pull.checks) {
    const [Sign, color, words] = CHECKS[pull.checks];
    lines.push([Sign, color, t(words)]);
  }
  return lines.map(([Sign, color, words]) => (
    <span key={words} className={cn("flex min-w-0 items-center gap-1.5 text-xs", color, className)}>
      <Sign strokeWidth={1.75} aria-hidden={true} className="size-3.5 shrink-0" />
      <span className="truncate">{words}</span>
    </span>
  ));
}

export function PullLines({ added, removed }: { added?: number | null; removed?: number | null }): ReactNode {
  if (!added && !removed) return null;
  return (
    <span dir="ltr" className="shrink-0 font-mono text-xs tabular-nums">
      <span className={PULL_COLOR.open}>+{added ?? 0}</span> <span className="text-destructive">−{removed ?? 0}</span>
    </span>
  );
}
