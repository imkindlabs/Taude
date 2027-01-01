// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { DropdownMenuItem } from "@/components/ui/dropdown-menu";
import { useT } from "@/i18n";
import {
  ArrowTurnBackwardIcon,
  CollapseIcon,
  PieChartIcon,
  Scroll01Icon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { PlusMenuGroup } from "./plus-menu-parts";
import { type SlashCommand, matchingCommands } from "./slash-commands";

const LOOK = {
  compact: [CollapseIcon, "chatComposer.compactHint"],
  context: [PieChartIcon, "composerSettings.showContext"],
  rewind: [ArrowTurnBackwardIcon, "rewind.pickDescription"],
  skills: [Scroll01Icon, "skills.manage"],
} as const satisfies Record<SlashCommand, readonly [unknown, string]>;

/** The commands a slash calls, shown while one is typed. Picking one does the same as typing and sending it. */
export function PlusCommandRows({
  query,
  onRun,
}: {
  query: string;
  onRun: (command: SlashCommand) => void;
}) {
  const t = useT();
  const commands = matchingCommands(query);
  if (commands.length === 0) return null;
  return (
    <PlusMenuGroup>
      {commands.map((command) => {
        const [icon, label] = LOOK[command];
        return (
          <DropdownMenuItem key={command} data-plus-command={command} onSelect={() => onRun(command)}>
            <HugeiconsIcon icon={icon} strokeWidth={1.75} />
            <span className="flex min-w-0 flex-1 items-baseline gap-2">
              <span dir="ltr" className="plus-item-label w-[calc(66px*var(--ui-space-scale,1))] shrink-0">
                /{command}
              </span>
              {/* One of them is a sentence elsewhere, with its full stop. */}
              <span className="truncate text-xs text-muted-foreground">{t(label).replace(/[.。।]$/u, "")}</span>
            </span>
          </DropdownMenuItem>
        );
      })}
    </PlusMenuGroup>
  );
}
