// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { useChatProjectScope } from "@/features/chat/chat-project-scope";
import { useSettingsDialogStore } from "@/features/settings/stores/settings-dialog-store";
import { useT } from "@/i18n";
import { useAuiState } from "@assistant-ui/react";
import { Brain03Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import type { ReactElement } from "react";
import { memoryChanges } from "./memory-changes";

/** Below an answer that wrote to memory: nothing about the user is kept without a sign of it. */
export function MemoryNote(): ReactElement | null {
  const t = useT();
  const projectId = useChatProjectScope();
  const changes = useAuiState(({ message }) => memoryChanges(message.content));
  if (!changes) return null;
  const { saved, project } = changes;
  const button = (
    <button
      type="button"
      onClick={() =>
        useSettingsDialogStore.getState().openDialog("personalization", {
          scrollTarget: "chat-memory",
          memoryScope: { projectId: project ? projectId : null },
        })
      }
      className="ms-1 flex h-6 cursor-pointer items-center gap-1 whitespace-nowrap rounded-md px-1 text-ui-11p5 text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
    >
      <HugeiconsIcon icon={Brain03Icon} strokeWidth={1.75} className="size-3.5" />
      {t(saved.length > 0 ? "memoryNote.saved" : "memoryNote.forgotten")}
    </button>
  );
  if (saved.length === 0) return button;
  return (
    <Tooltip>
      <TooltipTrigger asChild={true}>{button}</TooltipTrigger>
      <TooltipContent side="top" sideOffset={6} className="tooltip-compact max-w-72 whitespace-pre-line">
        {saved.join("\n")}
      </TooltipContent>
    </Tooltip>
  );
}
