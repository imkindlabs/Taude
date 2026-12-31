// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { Cancel01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useSettingsDialogStore } from "@/features/settings/stores/settings-dialog-store";
import { useT } from "@/i18n";
import { NEWS, noteNewsSeen, useNewsStore } from "./news";

/** A phone and a computer that show the same number. */
function Picture() {
  const box = { fill: "var(--card)", stroke: "currentColor", strokeWidth: 1.5 };
  const digits = { fill: "var(--foreground)", fontSize: 9.5, fontWeight: 600, textAnchor: "middle" as const };
  return (
    <svg viewBox="0 0 74 52" aria-hidden="true" className="h-[calc(46px*var(--ui-space-scale,1))] w-auto shrink-0 text-nav-fg-muted">
      <rect x="1" y="3" width="54" height="36" rx="5" {...box} />
      <path d="M20 47h16M28 39v8" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
      <text x="24" y="24.5" {...digits}>
        205
      </text>
      <rect x="46" y="12" width="26" height="39" rx="5" {...box} />
      <text x="59" y="31.5" {...digits}>
        205
      </text>
      <path d="M56 45h6" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
    </svg>
  );
}

/** Stands at the top of the sidebar after an update until it is closed or followed, and never again after that. */
export function NewsCard() {
  const t = useT();
  const seen = useNewsStore((state) => state.seen);
  if (seen === NEWS) return null;
  return (
    <div
      data-news={NEWS}
      className="relative mx-2.5 mt-2.5 shrink-0 rounded-md border border-border bg-wash-6 transition-colors hover:bg-wash-10 group-data-[collapsible=icon]:hidden dark:border-transparent"
    >
      <button
        type="button"
        onClick={() => {
          noteNewsSeen();
          useSettingsDialogStore.getState().openDialog("linked-devices");
        }}
        className="flex w-full cursor-pointer items-end gap-2 rounded-md p-2.5 text-left focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
      >
        <span className="min-w-0 flex-1">
          <span className="mb-1.5 inline-block rounded-[5px] bg-switched-on/10 px-1.5 py-1 text-ui-10 leading-none font-semibold text-switched-on">
            {t("shell.news.new")}
          </span>
          <span className="block min-h-[2lh] text-ui-13 leading-ui-18 font-medium text-pretty text-nav-fg">{t("shell.news.text")}</span>
        </span>
        <Picture />
      </button>
      <button
        type="button"
        aria-label={t("shell.news.close")}
        onClick={noteNewsSeen}
        className="absolute top-1 right-1 flex size-6 cursor-pointer items-center justify-center rounded-md text-nav-fg-muted hover:bg-nav-surface-hover hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
      >
        <HugeiconsIcon icon={Cancel01Icon} strokeWidth={1.75} className="size-3.5" />
      </button>
    </div>
  );
}
