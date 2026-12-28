// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { cn } from "@/lib/utils";
import type { Level } from "./api";
import { LEVELS } from "./words";

export function LevelChoice({ level, onChange }: { level: Level; onChange: (level: Level) => void }) {
  const t = useT();
  return (
    <div role="radiogroup" aria-label={t("computers.devices.mayThis")} className="grid w-full gap-2 sm:grid-cols-3">
      {LEVELS.map((option) => {
        const chosen = option.id === level;
        return (
          // biome-ignore lint/a11y/useSemanticElements: a boxed radio with two lines of text
          <button
            key={option.id}
            type="button"
            role="radio"
            aria-checked={chosen}
            onClick={() => onChange(option.id)}
            className={cn(
              "flex flex-col gap-1 rounded-[10px] border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring",
              chosen ? "border-switched-on" : "hover:bg-accent",
            )}
          >
            <span className={cn("font-medium text-sm", chosen && "text-switched-on")}>{t(option.name)}</span>
            <span className="text-muted-foreground text-xs leading-snug">{t(option.text)}</span>
          </button>
        );
      })}
    </div>
  );
}
