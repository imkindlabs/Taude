// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { cn } from "@/lib/utils";

/** The spinner's stand-in while a run waits on Allow / Deny: a question to answer. Its shape, not only its
 *  colour, tells it from the other signs; static, since motion means working. */
export function ApprovalMark({ className, testId }: { className: string; testId?: string }) {
  return (
    <svg
      viewBox="0 0 14 14"
      aria-hidden="true"
      data-testid={testId}
      className={cn("approval-mark shrink-0", className)}
    >
      <rect width="14" height="14" rx="3.5" className="fill-amber-700 dark:fill-amber-400" />
      <path
        d="M5.1 5.4c0-1.1.8-1.9 1.9-1.9s1.9.7 1.9 1.7c0 1.2-1.9 1.4-1.9 2.7"
        fill="none"
        strokeWidth="1.5"
        strokeLinecap="round"
        className="stroke-white dark:stroke-neutral-900"
      />
      <circle cx="7" cy="10.4" r=".95" className="fill-white dark:fill-neutral-900" />
    </svg>
  );
}
