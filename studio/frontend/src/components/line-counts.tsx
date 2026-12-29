// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { cn } from "@/lib/utils";

/** Lines a change added and took away. */
export function LineCounts({
  added,
  removed,
  className,
}: { added: number; removed: number; className?: string }) {
  if (!added && !removed) return null;
  return (
    <span className={cn("shrink-0 text-xs tabular-nums", className)}>
      {added ? (
        <span className="text-emerald-700 dark:text-emerald-400">+{added}</span>
      ) : null}
      {added && removed ? " " : null}
      {removed ? (
        <span className="text-red-700 dark:text-red-400">−{removed}</span>
      ) : null}
    </span>
  );
}
