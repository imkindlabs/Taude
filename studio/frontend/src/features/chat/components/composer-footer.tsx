// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { type ReactElement, useEffect, useState } from "react";
import { create } from "zustand";
import { EffortSlider } from "@/components/assistant-ui/composer-model-picker/effort-slider";
import { useComposerReasoning } from "@/components/assistant-ui/composer-model-picker/use-composer-reasoning";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";
import { useInDetachedChat } from "../runtime-provider";
import { ComposerWorkspaceRow, useIsNewChat } from "./composer-workspace-row";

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

const THINKING = [
  { value: "off", label: "Off" },
  { value: "on", label: "On" },
];

/** How hard the model thinks. The stops are the loaded model's own. */
export function EffortButton(): ReactElement | null {
  const t = useT();
  const reasoning = useComposerReasoning();
  const [open, setOpen] = useState(false);
  if (reasoning.disabled) return null;

  // A model that only switches thinking on and off gets two stops; one that can't change gets none.
  const switchOnly = reasoning.supportsReasoning && !reasoning.isEffort && !reasoning.lockedOn;
  const levels = reasoning.isEffort ? reasoning.levels : switchOnly ? THINKING : [];
  const fixed = levels.length < 2;
  const value = reasoning.isEffort ? reasoning.value : reasoning.enabled ? "on" : "off";
  const label = fixed
    ? "Fixed"
    : (levels.find((level) => level.value === value)?.label ?? value);

  return (
    <Popover open={open && !fixed} onOpenChange={setOpen}>
      <PopoverTrigger asChild={true}>
        <button
          type="button"
          data-effort-button=""
          disabled={fixed}
          title={fixed ? "This model always thinks the same amount" : "Effort"}
          className={cn(
            "inline-flex h-[calc(24px*var(--ui-space-scale,1))] cursor-pointer items-center rounded-[7px] px-2 text-ui-13 transition-colors hover:bg-wash-8 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default disabled:opacity-50 disabled:hover:bg-transparent",
            open && "bg-wash-8 text-foreground",
          )}
        >
          {label}
        </button>
      </PopoverTrigger>
      <PopoverContent
        side="top"
        align="end"
        sideOffset={8}
        className="w-[calc(264px*var(--ui-space-scale,1))] rounded-[14px] p-3.5"
      >
        <EffortSlider
          variant="faster-smarter"
          title={t("composerModelPicker.foot.effort")}
          levels={levels}
          value={value}
          onChange={(next) =>
            reasoning.isEffort ? reasoning.setValue(next) : reasoning.setEnabled(next === "on")
          }
        />
      </PopoverContent>
    </Popover>
  );
}

/** Under the message box: the folder on the left, effort and context on the right. */
export function ComposerFooter(): ReactElement {
  const detached = useInDetachedChat();
  const isNew = useIsNewChat();
  return (
    <div className="relative z-20 flex min-w-0 items-start justify-between gap-2">
      <div className="min-w-0 flex-1">
        <ComposerWorkspaceRow />
      </div>
      {detached ? null : (
        <div
          className={cn(
            "flex h-[calc(24px*var(--ui-space-scale,1))] shrink-0 items-center gap-0.5 pe-[calc(8px*var(--ui-space-scale,1))] text-muted-foreground",
            // The folder row's own margins, so both halves sit on one line.
            isNew
              ? "mt-[calc(12px*var(--ui-space-scale,1))]"
              : "mt-[calc(6px*var(--ui-space-scale,1))] mb-[calc(-8px*var(--ui-space-scale,1))]",
          )}
        >
          <EffortButton />
          <ContextMeterSlot />
        </div>
      )}
    </div>
  );
}
