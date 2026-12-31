// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { ReactElement, ReactNode } from "react";
import { matchRanges } from "@/features/chat/lib/match-ranges";

/** A text with the searched letters in the colour of things that are on. */
export function MatchedText({ text, query }: { text: string; query: string }): ReactElement {
  const parts: ReactNode[] = [];
  let at = 0;
  for (const [start, end] of matchRanges(text, query)) {
    if (start > at) parts.push(text.slice(at, start));
    parts.push(
      <mark key={start} className="bg-transparent font-medium text-switched-on">
        {text.slice(start, end)}
      </mark>,
    );
    at = end;
  }
  parts.push(text.slice(at));
  return <>{parts}</>;
}
