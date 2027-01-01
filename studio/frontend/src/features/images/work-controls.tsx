// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { AiMagicIcon, ArrowDown02Icon, ArrowLeft02Icon, ArrowRight02Icon, ArrowUp02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import type { ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { ParamSlider } from "@/features/chat";
import { useT } from "@/i18n";
import type { TranslationKey } from "@/i18n/messages";
import { cn } from "@/lib/utils";
import type { LocalizedEditMode } from "./api";
import { ANNOTATION_COLORS } from "./edit-conditioning";
import type { Sides } from "./work-stage";
import type { WorkflowId } from "./workflows";

/** One line beside the name: what this mode does with the image. */
export const MODE_HINTS: Record<Exclude<WorkflowId, "create">, TranslationKey> = {
  edit: "library.imagePage.hintEdit",
  transform: "library.imagePage.hintTransform",
  inpaint: "library.imagePage.hintInpaint",
  extend: "library.imagePage.hintExtend",
  upscale: "library.imagePage.hintUpscale",
  reference: "library.imagePage.hintReference",
};

export const PROMPT_HINTS: Record<WorkflowId, TranslationKey> = {
  create: "library.imagePage.describe",
  edit: "library.imagePage.describeChange",
  transform: "library.imagePage.describeNew",
  inpaint: "library.imagePage.describeArea",
  extend: "library.imagePage.describeEdges",
  upscale: "library.imagePage.describeOptional",
  reference: "library.imagePage.describeNew",
};

/** What a mode needs besides words, in one row over the box. */
export function ControlRow({ children }: { children: ReactNode }) {
  return <div data-testid="images-work-controls" className="flex flex-wrap items-center justify-center gap-1.5">{children}</div>;
}

export function ControlSlider(props: {
  label: string;
  value: number;
  min: number;
  max: number;
  step: number;
  onChange: (value: number) => void;
  format?: (value: number) => string;
}) {
  return (
    <div className="w-[calc(196px*var(--ui-space-scale,1))]">
      <ParamSlider {...props} />
    </div>
  );
}

const SIDES: readonly (readonly [keyof Sides, TranslationKey, typeof ArrowUp02Icon])[] = [
  ["left", "library.imagePage.left", ArrowLeft02Icon],
  ["top", "library.imagePage.top", ArrowUp02Icon],
  ["bottom", "library.imagePage.bottom", ArrowDown02Icon],
  ["right", "library.imagePage.right", ArrowRight02Icon],
];

export function SideChoice({ sides, onSides }: { sides: Sides; onSides: (sides: Sides) => void }) {
  const t = useT();
  return SIDES.map(([side, label, icon]) => (
    <Button
      key={side}
      type="button"
      variant="secondary"
      size="icon-sm"
      aria-label={t(label)}
      title={t(label)}
      aria-pressed={sides[side]}
      onClick={() => onSides({ ...sides, [side]: !sides[side] })}
      className="aria-pressed:bg-switched-on/12 aria-pressed:text-switched-on"
    >
      <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-4" />
    </Button>
  ));
}

/** Names a thing in the image to mark it, in place of painting over it. */
export function SelectByText({ children }: { children: ReactNode }) {
  const t = useT();
  return (
    <Popover>
      <PopoverTrigger asChild={true}>
        <Button type="button" variant="secondary" size="sm">
          <HugeiconsIcon icon={AiMagicIcon} strokeWidth={1.75} data-icon="inline-start" className="size-3.5" />
          {t("library.imagePage.selectByText")}
        </Button>
      </PopoverTrigger>
      <PopoverContent side="top" align="center" sideOffset={6} className="unsloth-plus-menu w-[calc(320px*var(--ui-space-scale,1))] p-3">
        {children}
      </PopoverContent>
    </Popover>
  );
}

const REGIONS: Record<LocalizedEditMode, TranslationKey> = {
  annotate: "library.imagePage.regionDraw",
  paint: "library.imagePage.regionPaint",
  mask: "library.imagePage.regionMask",
};

/** Whether the change is meant for the whole image or for a part that is marked on it. */
export function RegionChoice({
  modes,
  mode,
  onMode,
}: {
  modes: readonly LocalizedEditMode[];
  mode: LocalizedEditMode | null;
  onMode: (mode: LocalizedEditMode | null) => void;
}) {
  const t = useT();
  return (
    <Select value={mode ?? "off"} onValueChange={(next) => onMode(next === "off" ? null : (next as LocalizedEditMode))}>
      <SelectTrigger aria-label={t("library.imagePage.region")} className="h-8 w-auto gap-2 text-ui-13">
        <SelectValue />
      </SelectTrigger>
      <SelectContent>
        <SelectItem value="off">{t("library.imagePage.regionOff")}</SelectItem>
        {modes.map((one) => (
          <SelectItem key={one} value={one}>
            {t(REGIONS[one])}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}

export function ColorChoice({ color, onColor }: { color: string; onColor: (color: string) => void }) {
  return (
    <div className="flex items-center gap-1">
      {ANNOTATION_COLORS.map((one) => (
        <button
          key={one.value}
          type="button"
          aria-label={one.name}
          aria-pressed={color === one.value}
          onClick={() => onColor(one.value)}
          className={cn(
            "size-6 cursor-pointer rounded-md border-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
            color === one.value ? "border-foreground" : "border-transparent",
          )}
          style={{ backgroundColor: one.value }}
        />
      ))}
    </div>
  );
}
