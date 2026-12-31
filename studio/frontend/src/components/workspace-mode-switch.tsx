// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { CodeIcon, Message01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import type { ReactElement } from "react";
import { ApprovalMark } from "@/features/chat/components/approval-mark";
import type { WorkspaceMode } from "@/features/chat/stores/workspace-mode-store";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";

const SIDES = [
  { mode: "chat", label: "shell.commandPalette.chat", icon: Message01Icon, title: "shell.workspaceSwitch.chatHint" },
  { mode: "code", label: "settings.code.title", icon: CodeIcon, title: "shell.workspaceSwitch.codeHint" },
] as const;

/** The wide switch at the top of the sidebar. */
export function WorkspaceModeSwitch({
  mode,
  onChange,
  waiting = false,
  disabled = false,
  className,
}: {
  mode: WorkspaceMode;
  onChange: (mode: WorkspaceMode) => void;
  /** A chat on the other side waits for an answer. */
  waiting?: boolean;
  disabled?: boolean;
  className?: string;
}): ReactElement {
  const t = useT();
  return (
    <div
      role="tablist"
      aria-label={t("shell.workspaceSwitch.label")}
      data-workspace-switch={mode}
      className={cn(
        "relative grid grid-cols-2 rounded-[10px] bg-wash-6 p-0.5 group-data-[collapsible=icon]:grid-cols-1",
        className,
      )}
    >
      <span
        aria-hidden="true"
        className={cn(
          "absolute inset-y-0.5 left-0.5 w-[calc(50%-2px)] rounded-[8px] bg-background shadow-[0_1px_2px_rgb(0_0_0/0.12),0_0_0_0.5px_rgb(0_0_0/0.08)] transition-transform duration-200 ease-out motion-reduce:transition-none dark:bg-wash-15 dark:shadow-none group-data-[collapsible=icon]:hidden",
          mode === "code" && "translate-x-full",
        )}
      />
      {SIDES.map((side) => {
        const active = side.mode === mode;
        return (
          <button
            key={side.mode}
            type="button"
            role="tab"
            aria-selected={active}
            title={t(side.title)}
            disabled={disabled}
            onClick={() => {
              if (!active) onChange(side.mode);
            }}
            className={cn(
              "relative z-10 inline-flex h-[calc(30px*var(--ui-space-scale,1))] min-w-0 cursor-pointer items-center justify-center gap-[calc(7px*var(--ui-space-scale,1))] rounded-[8px] text-ui-13p5 font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default",
              active
                ? "text-foreground group-data-[collapsible=icon]:bg-wash-15"
                : "text-muted-foreground hover:text-foreground",
            )}
          >
            <HugeiconsIcon icon={side.icon} strokeWidth={1.9} className="size-[calc(15px*var(--ui-space-scale,1))] shrink-0" />
            <span className="truncate group-data-[collapsible=icon]:sr-only">{t(side.label)}</span>
            {waiting && !active ? (
              <>
                <span className="sr-only"> {t("shell.navigation.chatAwaitingApproval")}</span>
                <ApprovalMark
                  testId="side-approval"
                  className="size-3.5 group-data-[collapsible=icon]:absolute group-data-[collapsible=icon]:right-0.5 group-data-[collapsible=icon]:top-0.5 group-data-[collapsible=icon]:size-2.5"
                />
              </>
            ) : null}
          </button>
        );
      })}
    </div>
  );
}
