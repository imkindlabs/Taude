// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { HelpCircleIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactElement, useEffect, useState } from "react";
import { create } from "zustand";
import { ComposerModelPicker } from "@/components/assistant-ui/composer-model-picker/composer-model-picker";
import { useComposerReasoning } from "@/components/assistant-ui/composer-model-picker/use-composer-reasoning";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";
import { useAsksFirst } from "../hooks/use-asks-first";
import { PermissionModeComposerPill } from "../permission-mode-select";
import { useInDetachedChat } from "../runtime-provider";
import { ComposerWorkspaceRow, useIsNewChat } from "./composer-workspace-row";
import { EffortBar } from "./effort-bar";

/** The chat page draws the context ring, which it owns, into the message box's footer. */
export const useContextMeterHost = create<{ host: HTMLElement | null }>(() => ({ host: null }));

function ContextMeterSlot(): ReactElement {
  const [slot, setSlot] = useState<HTMLElement | null>(null);
  useEffect(() => {
    if (!slot) return;
    useContextMeterHost.setState({ host: slot });
    return () =>
      useContextMeterHost.setState((state) => (state.host === slot ? { host: null } : state));
  }, [slot]);
  return <div ref={setSlot} data-context-meter="" className="flex shrink-0 items-center empty:hidden" />;
}

/** How hard the model thinks. The stops are the loaded model's own. */
export function EffortButton(): ReactElement | null {
  const t = useT();
  const reasoning = useComposerReasoning();
  const [open, setOpen] = useState(false);
  if (reasoning.disabled) return null;

  // A model that only switches thinking on and off gets two stops; one that can't change gets none.
  const switchOnly = reasoning.supportsReasoning && !reasoning.isEffort && !reasoning.lockedOn;
  const levels = reasoning.isEffort ? reasoning.levels : switchOnly ? [{ value: "off", label: t("settings.general.notifications.frequency.off") }, { value: "on", label: t("settings.mcp.status.on") }] : [];
  // Nothing to choose, nothing to show.
  if (levels.length < 2) return null;
  const value = reasoning.isEffort ? reasoning.value : reasoning.enabled ? "on" : "off";
  const at = Math.max(0, levels.findIndex((level) => level.value === value));
  // Beside the model's name a bare "On" would not say what is on.
  const label = switchOnly
    ? t(reasoning.enabled ? "composerModelPicker.chip.thinking" : "thinkingLevels.off")
    : (levels[at]?.label ?? value);
  const title = t(switchOnly ? "composerModelPicker.chip.thinking" : "composerModelPicker.foot.effort");
  const top = levels.length > 2 && at === levels.length - 1;

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild={true}>
        <button
          type="button"
          data-effort-button=""
          title={title}
          className={cn(
            "inline-flex h-[calc(24px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center rounded-[7px] px-2 text-ui-13 transition-colors hover:bg-wash-8 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default disabled:opacity-50 disabled:hover:bg-transparent",
            open && "bg-wash-8 text-foreground",
            top && "text-[#ff1420] hover:text-[#ff1420]",
          )}
        >
          {label}
        </button>
      </PopoverTrigger>
      <PopoverContent
        side="top"
        align="end"
        sideOffset={8}
        className="w-[calc(288px*var(--ui-space-scale,1))] gap-0 rounded-xl p-4"
        // The bar, not the question mark, so the arrow keys work at once and no tip pops up.
        onOpenAutoFocus={(event) => {
          event.preventDefault();
          (event.currentTarget as HTMLElement).querySelector<HTMLElement>("[role=slider]")?.focus({ preventScroll: true });
        }}
      >
        <EffortBar
          title={title}
          levels={levels}
          value={value}
          usual={reasoning.usual}
          onChange={(next) =>
            reasoning.isEffort ? reasoning.setValue(next) : reasoning.setEnabled(next === "on")
          }
          help={
            <Tooltip>
              <TooltipTrigger asChild={true}>
                <button
                  type="button"
                  aria-label={t("chatComposer.effort.whatItDoes")}
                  className="cursor-default rounded-md text-muted-foreground hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                >
                  <HugeiconsIcon icon={HelpCircleIcon} strokeWidth={1.75} className="size-4" />
                </button>
              </TooltipTrigger>
              <TooltipContent side="top" align="end" className="max-w-56">
                {t("chatComposer.effort.help")}
              </TooltipContent>
            </Tooltip>
          }
        />
      </PopoverContent>
    </Popover>
  );
}

/** Under the message box: where the chat works on the left; model, effort and context on the right. */
export function ComposerFooter({ side }: { side: "top" | "bottom" }): ReactElement {
  const detached = useInDetachedChat();
  const isNew = useIsNewChat();
  const asksFirst = useAsksFirst();
  // The folder row's own margins, so both halves sit on one line.
  const line = isNew
    ? "mt-[calc(12px*var(--ui-space-scale,1))]"
    : "mt-[calc(6px*var(--ui-space-scale,1))] mb-[calc(-8px*var(--ui-space-scale,1))]";
  return (
    <div className="composer-footer relative z-20 flex min-w-0 items-start justify-between gap-2">
      <div className="flex min-w-0 flex-1 items-start">
        <ComposerWorkspaceRow />
        {detached || !asksFirst ? null : (
          <div className={cn("composer-permission flex shrink-0 items-center text-ui-13 text-muted-foreground first:ps-[calc(6px*var(--ui-space-scale,1))]", line)}>
            <PermissionModeComposerPill side={side} underBox={true} />
          </div>
        )}
      </div>
      {detached ? null : (
        <div
          className={cn(
            "flex h-[calc(24px*var(--ui-space-scale,1))] min-w-0 shrink-0 items-center gap-0.5 pe-[calc(8px*var(--ui-space-scale,1))] text-muted-foreground",
            line,
          )}
        >
          <ComposerModelPicker side={side} effortElsewhere={true} />
          <EffortButton />
          <ContextMeterSlot />
        </div>
      )}
    </div>
  );
}
