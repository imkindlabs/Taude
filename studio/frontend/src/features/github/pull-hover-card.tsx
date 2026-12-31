// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { ComponentProps, ReactElement, ReactNode } from "react";
import { HoverCard, HoverCardContent, HoverCardTrigger } from "@/components/ui/hover-card";
import { SidebarMenuItem } from "@/components/ui/sidebar";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";
import type { Pull } from "./pull-requests";
import { PULL_COLOR, PullHealth, PullLines, PullSign } from "./pull-sign";

/** A sidebar row that opens the card it stands in. */
export function PullRowItem(props: ComponentProps<typeof SidebarMenuItem>): ReactElement {
  return (
    <HoverCardTrigger asChild={true}>
      <SidebarMenuItem {...props} />
    </HoverCardTrigger>
  );
}

/** What a chat's pull request is, beside its row, which has to be a `PullRowItem`. */
export function PullHoverCard({
  pull,
  onOpen,
  children,
}: { pull: Pull; onOpen: () => void; children: ReactNode }): ReactElement {
  const t = useT();
  return (
    <HoverCard openDelay={400} closeDelay={120}>
      {children}
      <HoverCardContent side="right" align="center" sideOffset={6} className="w-auto max-w-96 rounded-[10px] p-0">
        <button
          type="button"
          onClick={onOpen}
          className="flex w-full min-w-0 cursor-pointer flex-col gap-1 rounded-[10px] px-3.5 py-2.5 text-start focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          <span dir="auto" className="max-w-full truncate font-medium text-sm">
            {pull.title}
          </span>
          <span className="flex max-w-full items-center gap-1.5 text-muted-foreground text-xs">
            <PullSign pull={pull} className="size-3.5" />
            <span className={cn("font-medium", PULL_COLOR[pull.state])}>{t(`shell.pull.${pull.state}`)}</span>
            <span className="min-w-0 truncate" dir="ltr">
              {pull.repository} #{pull.number}
            </span>
            <PullLines added={pull.added} removed={pull.removed} />
          </span>
          <PullHealth pull={pull} />
        </button>
      </HoverCardContent>
    </HoverCard>
  );
}
