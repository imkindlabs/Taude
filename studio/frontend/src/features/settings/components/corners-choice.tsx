// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { RadioGroup } from "@/components/ui/radio-group";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";
import { RadioGroup as RadioGroupPrimitive } from "radix-ui";
import {
  type CornersSetting,
  useAppearanceCustomStore,
} from "../stores/appearance-custom-store";

/** The corner of a message, a button, the message box and its own button in the drawing. */
const LOOKS: readonly [CornersSetting, number, number, number, number][] = [
  ["boxy", 2, 2, 3, 2],
  ["mixed", 5, 99, 3, 2],
  ["round", 6, 99, 99, 99],
];

const shape = (radius: number) => ({
  borderRadius: `calc(${radius}px * var(--ui-space-scale, 1))`,
});

export function CornersChoice() {
  const t = useT();
  const corners = useAppearanceCustomStore((s) => s.customization.corners);
  const patch = useAppearanceCustomStore((s) => s.patch);
  return (
    <RadioGroup
      value={corners}
      onValueChange={(next) => patch({ corners: next as CornersSetting })}
      aria-label={t("settings.appearance.custom.corners.label")}
      className="w-[calc(22rem*var(--ui-space-scale,1))] max-w-full grid-cols-3 gap-2"
    >
      {LOOKS.map(([look, message, button, box, send]) => {
        const chosen = corners === look;
        return (
          <RadioGroupPrimitive.Item
            key={look}
            value={look}
            className="group flex cursor-pointer flex-col items-center gap-1.5 outline-none"
          >
            <span
              aria-hidden="true"
              className={cn(
                "flex w-full flex-col gap-1.5 rounded-lg border bg-background p-2 transition-colors group-focus-visible:ring-2 group-focus-visible:ring-ring",
                chosen
                  ? "border-switched-on"
                  : "border-border group-hover:border-[color-mix(in_srgb,var(--foreground)_calc(30%*var(--contrast-wash-gain,1)),transparent)]",
              )}
            >
              <span className="h-3.5 w-3/5 self-end bg-wash-10" style={shape(message)} />
              <span className="h-2.5 w-2/5 bg-wash-30" style={shape(button)} />
              <span
                className="flex h-4.5 items-center justify-end border border-border bg-wash-5 p-0.5"
                style={shape(box)}
              >
                <span className="size-3 bg-foreground" style={shape(send)} />
              </span>
            </span>
            <span className={cn("text-xs", chosen ? "text-foreground" : "text-muted-foreground")}>
              {t(`settings.appearance.custom.corners.${look}`)}
            </span>
          </RadioGroupPrimitive.Item>
        );
      })}
    </RadioGroup>
  );
}
