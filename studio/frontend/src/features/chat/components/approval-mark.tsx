// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { cn } from "@/lib/utils";

/** The spinner's stand-in while a run waits on Allow / Deny. Its shape, not only its colour, tells it from
 *  the unread dot (amber-accent themes, colour-blind users); static, since motion means working. */
export function ApprovalMark({ className, testId }: { className: string; testId?: string }) {
  return (
    <svg
      viewBox="0 0 14 14"
      aria-hidden="true"
      data-testid={testId}
      className={cn("shrink-0", className)}
    >
      <circle cx="7" cy="7" r="7" className="fill-amber-700 dark:fill-amber-400" />
      <path
        d="M7 3.6v4.1"
        strokeWidth="1.8"
        strokeLinecap="round"
        className="stroke-white dark:stroke-neutral-900"
      />
      <circle cx="7" cy="10.3" r="1" className="fill-white dark:fill-neutral-900" />
    </svg>
  );
}
