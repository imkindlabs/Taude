// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { keyCaps } from "@/features/settings/lib/key-caps";
import type { ReactElement } from "react";

export interface SendWay {
  label: string;
  /** The person's own keys; none when they took them away. */
  keys: string | null;
}

/** What the send button can do, each with its keys. */
export function SendKeys({ ways }: { ways: readonly SendWay[] }): ReactElement {
  return (
    <div className="flex flex-col gap-1 py-0.5">
      {ways.map((way) => (
        <div key={way.label} className="flex items-center justify-between gap-6">
          <span>{way.label}</span>
          {way.keys ? (
            <span className="flex gap-1">
              {keyCaps(way.keys).map((key) => (
                <kbd
                  key={key}
                  className="flex h-[calc(18px*var(--ui-space-scale,1))] min-w-[calc(18px*var(--ui-space-scale,1))] items-center justify-center rounded-[5px] bg-wash-10 px-1 font-sans text-ui-11 text-muted-foreground"
                >
                  {key}
                </kbd>
              ))}
            </span>
          ) : null}
        </div>
      ))}
    </div>
  );
}
