// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { type ShortcutId, useAnyFieldShortcutLabel } from "@/features/settings";
import { keyCaps } from "@/features/settings/lib/key-caps";
import { cn } from "@/lib/utils";
import type { ReactElement } from "react";

/** The keys on an answer's own button. Pale while a written message keeps them from answering. */
export function AnswerKeys({ id, resting = false }: { id: ShortcutId; resting?: boolean }): ReactElement | null {
  const label = useAnyFieldShortcutLabel(id);
  if (!label) return null;
  return (
    <span
      aria-hidden={true}
      data-answer-keys={id}
      className={cn(
        "ms-1 font-sans text-ui-10p5 font-normal transition-opacity pointer-coarse:hidden",
        resting ? "opacity-25" : "opacity-60",
      )}
    >
      {keyCaps(label).join(" ")}
    </span>
  );
}
