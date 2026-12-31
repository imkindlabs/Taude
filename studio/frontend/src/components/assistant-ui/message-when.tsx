// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import type { ReactElement } from "react";
import { timeAgo } from "@/features/chat/lib/time-ago";
import { useLocale, useT } from "@/i18n";
import { formatFullMessageDate, formatMessageDate } from "@/lib/format-message-date";
import { useMinuteClock } from "@/lib/minute-clock";
import { useTimeFormat } from "@/lib/time-format";
import { cn } from "@/lib/utils";

/** When a message was sent or finished, and how long ago in brackets: "3:05 AM (2 min ago)". */
export function MessageWhen({ at, className }: { at: number; className?: string }): ReactElement {
  const t = useT();
  const locale = useLocale();
  const now = useMinuteClock();
  useTimeFormat();
  const clock = formatMessageDate(at, now, locale, {
    today: (time) => time,
    yesterday: (time) => t("common.yesterdayAt", { time }),
  });
  return (
    <time
      dateTime={new Date(at).toISOString()}
      title={formatFullMessageDate(at, locale, { seconds: true })}
      className={cn(
        "aui-message-when shrink-0 select-none px-1 text-ui-11p5 text-muted-foreground tabular-nums",
        className,
      )}
    >
      {clock} <span className="opacity-75">({timeAgo(locale, at, now) || t("messageActions.justNow")})</span>
    </time>
  );
}
