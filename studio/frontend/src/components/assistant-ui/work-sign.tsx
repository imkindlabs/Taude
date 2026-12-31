// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { ReplyActivity } from "@/features/chat";
import { cn } from "@/lib/utils";

const NINE = [0, 1, 2, 3, 4, 5, 6, 7, 8];

/** Nine small squares that move in their own way for each thing a model does; see .work-sign in index.css. */
export function WorkSign({ doing, className }: { doing: ReplyActivity; className?: string }) {
  return (
    <span aria-hidden="true" data-work-sign={doing} className={cn("work-sign", className)}>
      {NINE.map((square) => (
        <span key={square} />
      ))}
    </span>
  );
}
