// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type KeyboardEvent, type ReactElement, useEffect, useRef } from "react";
import { ShortcutKbd } from "@/components/ui/shortcut-kbd";
import { COLOR_THEMES, type ThemeModeColors } from "@/features/settings/lib/color-themes";
import { type Theme, useTheme } from "@/features/settings/stores/theme-store";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";

const LOOKS = ["light", "dark", "system"] as const satisfies readonly Theme[];

/** The app in small: the list on the left, an answer, the message box. */
function SmallWindow({ colors, className }: { colors: ThemeModeColors; className?: string }): ReactElement {
  const wash = (part: number) => `color-mix(in oklab, ${colors.foreground} ${part}%, ${colors.background})`;
  const line = (width: string, part = 22) => (
    <span className="h-1 rounded-[1px]" style={{ width, backgroundColor: wash(part) }} />
  );
  return (
    <span className={cn("absolute inset-0 flex", className)} style={{ backgroundColor: colors.background }}>
      <span className="flex w-[28%] flex-col gap-1.5 p-2.5" style={{ backgroundColor: wash(5) }}>
        {line("80%", 45)}
        {line("55%")}
        {line("70%")}
        {line("45%")}
      </span>
      <span className="flex flex-1 flex-col gap-1.5 p-2.5">
        <span className="h-3 w-[45%] self-end rounded-[3px]" style={{ backgroundColor: wash(10) }} />
        {line("85%")}
        {line("70%")}
        {line("40%")}
        <span
          className="mt-auto flex h-5 items-center justify-end rounded-[4px] p-1"
          style={{ backgroundColor: wash(8), boxShadow: `inset 0 0 0 1px ${wash(14)}` }}
        >
          <span className="size-3 rounded-[2px]" style={{ backgroundColor: colors.accent }} />
        </span>
      </span>
    </span>
  );
}

export function LookStep({ onNext }: { onNext: () => void }): ReactElement {
  const t = useT();
  const { theme, setTheme } = useTheme();
  const listRef = useRef<HTMLDivElement>(null);
  const { light, dark } = COLOR_THEMES.standard;

  useEffect(() => {
    listRef.current?.querySelector<HTMLElement>('[aria-checked="true"]')?.focus({ preventScroll: true });
  }, []);

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    if (event.key === "Enter") {
      event.preventDefault();
      if (!event.repeat) onNext();
      return;
    }
    const forward = getComputedStyle(event.currentTarget).direction === "rtl" ? "ArrowLeft" : "ArrowRight";
    const step = [forward, "ArrowDown"].includes(event.key) ? 1 : event.key.startsWith("Arrow") ? -1 : 0;
    const at = step !== 0 ? (LOOKS.indexOf(theme) + step + LOOKS.length) % LOOKS.length : Number(event.key) - 1;
    const next = LOOKS[at];
    if (!next) return;
    event.preventDefault();
    setTheme(next);
    event.currentTarget.querySelectorAll<HTMLElement>("[role=radio]")[at]?.focus();
  };

  return (
    <div
      ref={listRef}
      role="radiogroup"
      aria-label={t("onboarding.look.title")}
      onKeyDown={onKeyDown}
      className="grid grid-cols-3 gap-2.5"
    >
      {LOOKS.map((look, index) => {
        const chosen = theme === look;
        return (
          <button
            key={look}
            type="button"
            role="radio"
            aria-checked={chosen}
            tabIndex={chosen ? 0 : -1}
            onClick={() => setTheme(look)}
            className={cn(
              "cursor-pointer rounded-lg border p-1.5 outline-none transition-colors",
              chosen ? "border-switched-on bg-switched-on/10" : "border-border hover:border-ring",
            )}
          >
            <span
              aria-hidden="true"
              className="relative block h-[calc(112px*var(--ui-space-scale,1))] overflow-hidden rounded-md"
            >
              <SmallWindow colors={look === "dark" ? dark : light} />
              {look === "system" ? (
                <SmallWindow colors={dark} className="[clip-path:polygon(62%_0,100%_0,100%_100%,38%_100%)]" />
              ) : null}
            </span>
            <span className="flex items-center justify-between gap-2 px-1.5 pt-2 pb-1">
              <span className="truncate font-medium text-sm">{t(`settings.appearance.theme.${look}`)}</span>
              <ShortcutKbd className={cn("text-xs", chosen ? "text-foreground" : "text-muted-foreground")}>
                {index + 1}
              </ShortcutKbd>
            </span>
          </button>
        );
      })}
    </div>
  );
}
