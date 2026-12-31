// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Spinner } from "@/components/ui/spinner";
import type { StartVoice, VoicePreview } from "@/features/chat/voice/voice-preview";
import { useT } from "@/i18n";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { PlayIcon } from "@/lib/play-icon";
import { cn } from "@/lib/utils";
import { StopIcon, Tick02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type KeyboardEvent, type ReactElement, type ReactNode, useRef, useState } from "react";

export interface VoiceOption {
  id: string;
  name: string;
  detail?: string;
  /** Nothing to hear, as for "Same as in Settings". */
  silent?: boolean;
}

export interface VoiceGroup {
  label?: string;
  voices: readonly VoiceOption[];
}

/** Plays a voice, and stops it again. Never by itself. */
export function VoicePlay({ id, name, start, preview, className, children }: {
  id: string;
  name: string;
  start: StartVoice;
  preview: VoicePreview;
  className?: string;
  /** Words beside the sign. */
  children?: ReactNode;
}): ReactElement {
  const t = useT();
  const on = preview.id === id;
  return (
    <button
      type="button"
      aria-label={`${t(on ? "settings.voice.readAloud.stopAction" : "settings.voice.readAloud.listen")}: ${name}`}
      onClick={() => preview.toggle(id, start)}
      className={cn(
        "flex size-[calc(28px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-muted hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring",
        on && "text-switched-on!",
        className,
      )}
    >
      {on && preview.waiting ? (
        <Spinner className="size-3.5" />
      ) : on ? (
        <HugeiconsIcon icon={StopIcon} strokeWidth={1.75} className="size-3.5 fill-current" />
      ) : (
        <PlayIcon className="size-3.5" />
      )}
      {children}
    </button>
  );
}

const NOW = "\0now";

/** Picks a voice from a list in which each one can be heard first. */
export function VoicePicker({ label, value, groups, onPick, listen, now, preview, disabled, className }: {
  label: string;
  value: string;
  groups: readonly VoiceGroup[];
  onPick: (id: string) => void;
  listen: (id: string) => StartVoice;
  /** What the picked voice says, when it is not simply its own row. */
  now?: StartVoice | null;
  preview: VoicePreview;
  disabled?: boolean;
  className?: string;
}): ReactElement {
  const [open, setOpen] = useState(false);
  const list = useRef<HTMLDivElement>(null);
  const picked = groups.flatMap((group) => group.voices).find((voice) => voice.id === value);
  const start = now === undefined ? (picked && !picked.silent ? listen(picked.id) : null) : now;
  const show = (next: boolean) => {
    setOpen(next);
    if (!next) preview.stop();
  };
  const step = (event: KeyboardEvent) => {
    const by = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
    if (!by) return;
    event.preventDefault();
    const rows = [...(list.current?.querySelectorAll<HTMLElement>("[role=radio]") ?? [])];
    const at = rows.findIndex((row) => row.parentElement?.contains(document.activeElement));
    rows[Math.min(rows.length - 1, Math.max(0, at + by))]?.focus();
  };
  return (
    <Popover open={open} onOpenChange={show}>
      <div
        className={cn(
          "flex h-8 w-56 min-w-0 items-center rounded-md border border-border bg-background dark:border-transparent dark:bg-[rgb(255_255_255_/_calc(0.06*var(--contrast-wash-gain,1)))]",
          disabled && "opacity-50",
          className,
        )}
      >
        {start ? <VoicePlay id={NOW} name={picked?.name ?? label} start={start} preview={preview} className="ms-0.5" /> : null}
        <PopoverTrigger asChild={true} disabled={disabled}>
          <button
            type="button"
            aria-label={`${label}: ${picked?.name ?? ""}`}
            className={cn(
              "flex h-full min-w-0 flex-1 cursor-pointer items-center gap-1.5 rounded-md pe-3.5 text-sm focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring disabled:cursor-not-allowed",
              start ? "ps-1.5" : "ps-3.5",
            )}
          >
            <span className="truncate">{picked?.name}</span>
            {picked?.detail ? <span className="shrink-0 text-muted-foreground">{picked.detail}</span> : null}
            <HugeiconsIcon icon={ChevronDownStandardIcon} strokeWidth={2} className="ms-auto size-4 shrink-0 text-muted-foreground" />
          </button>
        </PopoverTrigger>
      </div>
      <PopoverContent
        align="end"
        sideOffset={4}
        className="w-64 gap-0 p-1"
        onOpenAutoFocus={(event) => {
          event.preventDefault();
          const row = list.current?.querySelector<HTMLElement>("[aria-checked=true]") ?? list.current?.querySelector<HTMLElement>("[role=radio]");
          row?.focus({ preventScroll: true });
          row?.scrollIntoView({ block: "nearest" });
        }}
      >
        <div ref={list} role="radiogroup" aria-label={label} onKeyDown={step} className="max-h-72 overflow-y-auto overscroll-contain">
          {groups.map((group, index) =>
            group.voices.length > 0 ? (
              <div key={group.label ?? index} role="presentation">
                {group.label ? <div className="px-3 pb-1.5 pt-2.5 text-xs text-muted-foreground">{group.label}</div> : null}
                {group.voices.map((voice) => (
                  <div key={voice.id} role="presentation" className="flex min-h-menu-row items-center rounded-md hover:bg-accent has-[[role=radio]:focus-visible]:bg-accent">
                    {voice.silent ? (
                      <span className="w-[calc(28px*var(--ui-space-scale,1))] shrink-0" />
                    ) : (
                      <VoicePlay id={voice.id} name={voice.name} start={listen(voice.id)} preview={preview} />
                    )}
                    <button
                      type="button"
                      role="radio"
                      aria-checked={voice.id === value}
                      onClick={() => {
                        onPick(voice.id);
                        show(false);
                      }}
                      className="flex min-w-0 flex-1 cursor-pointer items-center gap-1.5 self-stretch rounded-md px-1.5 text-start text-sm outline-none"
                    >
                      <span className="truncate">{voice.name}</span>
                      {voice.detail ? <span className="shrink-0 text-muted-foreground">{voice.detail}</span> : null}
                      {voice.id === value ? <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="ms-auto me-1.5 size-4 shrink-0" /> : null}
                    </button>
                  </div>
                ))}
              </div>
            ) : null,
          )}
        </div>
      </PopoverContent>
    </Popover>
  );
}
