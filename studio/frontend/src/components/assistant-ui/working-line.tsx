// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { visibleInterval } from "@/lib/visible-interval";
import { useAuiState } from "@assistant-ui/react";
import { type FC, useEffect, useState } from "react";

/** How long each word stays, in seconds. */
const STAY = 5;

function lasted(seconds: number): string {
  const two = (value: number) => String(value).padStart(2, "0");
  const minutes = Math.floor(seconds / 60);
  return minutes < 60
    ? `${minutes}:${two(seconds % 60)}`
    : `${Math.floor(minutes / 60)}:${two(minutes % 60)}:${two(seconds % 60)}`;
}

/** While there is nothing more exact to say: one word after another, and how long it has taken. */
export const WorkingWords: FC = () => {
  const t = useT();
  const [mounted] = useState(() => ({ at: Date.now(), offset: Math.floor(Math.random() * 1000) }));
  const [now, setNow] = useState(mounted.at);
  // The answer's own beginning, so the time goes on between its steps.
  const began = useAuiState(({ message }) => message.createdAt?.getTime()) ?? mounted.at;
  useEffect(() => visibleInterval(() => setNow(Date.now()), 1000), []);

  const words = t("generationStats.words").split("|");
  const turn = Math.floor((now - mounted.at) / 1000 / STAY) + mounted.offset;
  const seconds = Math.floor((now - began) / 1000);
  return (
    <span data-slot="working-words" className="flex min-w-0 items-baseline gap-2 text-sm text-muted-foreground">
      <span className="sr-only">{t("generationStats.working")}</span>
      <span key={turn} aria-hidden={true} className="generating-glint min-w-0 text-ellipsis animate-in fade-in-0 duration-300">
        {words[turn % words.length]}
      </span>
      {seconds >= 3 ? (
        <span aria-hidden={true} className="shrink-0 text-ui-12 tabular-nums opacity-60">
          {seconds < 60 ? t("messageActions.secondsShort", { seconds }) : lasted(seconds)}
        </span>
      ) : null}
    </span>
  );
};
