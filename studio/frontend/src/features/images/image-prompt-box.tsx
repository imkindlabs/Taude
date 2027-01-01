// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import {
  ClipboardPasteIcon,
  ImageAdd02Icon,
  PaintBoardIcon,
  PlusSignIcon,
  SparklesIcon,
  Upload01Icon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { ArrowUpIcon } from "lucide-react";
import { type ClipboardEvent, type ReactNode, type Ref, useLayoutEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { TooltipIconButton } from "@/components/assistant-ui/tooltip-icon-button";
import { DeferredTextarea } from "@/components/deferred-textarea";
import { ASPECT_RATIOS } from "@/components/aspect-ratios";
import { SegmentedControl } from "@/components/segmented-control";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Spinner } from "@/components/ui/spinner";
import { isImeComposing } from "@/features/settings";
import { useT } from "@/i18n";
import { StopIcon } from "@/lib/media-control-icons";
import { cn } from "@/lib/utils";
import { ratioKey, ratioName } from "./lib/image-shape";
import { type ImageStyleId, STYLE_IDS } from "./lib/image-styles";
import { imageCountLabel } from "./lib/image-wall";

const MENU_ICON = "size-icon";

/** The chat's message box, for an image: what is written here is the same prompt the form holds. */
export function ImagePromptBox({
  placeholder,
  prompt,
  onPrompt,
  onPaste,
  inputRef,
  active,
  canSend,
  onSend,
  running,
  onStop,
  onSource,
  onImport,
  onPasteParameters,
  onImprove,
  chips,
}: {
  placeholder: string;
  prompt: string;
  onPrompt: (text: string) => void;
  onPaste: (event: ClipboardEvent<HTMLTextAreaElement>) => void;
  inputRef: Ref<HTMLTextAreaElement>;
  active: boolean;
  /** Also true while an image is made, when what is written can wait behind it. */
  canSend: boolean;
  onSend: () => void;
  running: { stopping: boolean } | null;
  onStop: () => void;
  onSource: () => void;
  onImport: () => void;
  onPasteParameters: () => void;
  /** Absent for a model that has no prompt enhancer. */
  onImprove?: () => void;
  /** The choices beside the plus: style, shape and number. */
  chips: ReactNode;
}) {
  const t = useT();
  const latest = useRef({ canSend, onSend });
  useLayoutEffect(() => {
    latest.current = { canSend, onSend };
  });
  return (
    <div className="unsloth-composer-surface">
      <div className="unsloth-composer-line" data-expanded="true">
        <DeferredTextarea
          ref={inputRef}
          data-type-to-activate="prompt"
          aria-label={placeholder}
          placeholder={placeholder}
          rows={1}
          dir="auto"
          value={prompt}
          onValueChange={onPrompt}
          onPaste={onPaste}
          onKeyDown={(event) => {
            if (event.key !== "Enter" || event.shiftKey || event.repeat || isImeComposing(event.nativeEvent)) return;
            event.preventDefault();
            // Typing reaches the page a moment late, so hand over the last letters before sending.
            const text = event.currentTarget.value;
            flushSync(() => onPrompt(text));
            if (latest.current.canSend) latest.current.onSend();
          }}
          className="unsloth-composer-input max-h-[calc(216px*var(--ui-space-scale,1))] rounded-none border-0 md:text-ui-15 dark:bg-transparent dark:focus-visible:bg-transparent"
        />
        <div className="unsloth-composer-left">
          <DropdownMenu>
            <DropdownMenuTrigger asChild={true}>
              <button
                type="button"
                aria-label={t("library.menu.moreActions")}
                title={t("library.menu.moreActions")}
                className="unsloth-composer-plus"
              >
                <HugeiconsIcon
                  icon={PlusSignIcon}
                  className="size-[calc(19px*var(--ui-space-scale,1))] stroke-[1.75px]"
                />
              </button>
            </DropdownMenuTrigger>
            <DropdownMenuContent side="top" align="start" sideOffset={6} className="unsloth-plus-menu w-64">
              {(
                [
                  [ImageAdd02Icon, "library.imagePage.addSource", onSource],
                  [Upload01Icon, "library.imagePage.importSettings", onImport],
                  [ClipboardPasteIcon, "library.imagePage.pasteParameters", onPasteParameters],
                ] as const
              ).map(([icon, label, run]) => (
                <DropdownMenuItem key={label} onSelect={run}>
                  <HugeiconsIcon icon={icon} strokeWidth={1.75} className={MENU_ICON} />
                  {t(label)}
                </DropdownMenuItem>
              ))}
              {onImprove ? (
                <>
                  <DropdownMenuSeparator />
                  <DropdownMenuItem onSelect={onImprove}>
                    <HugeiconsIcon icon={SparklesIcon} strokeWidth={1.75} className={MENU_ICON} />
                    {t("library.imagePage.improvePrompt")}
                  </DropdownMenuItem>
                </>
              ) : null}
            </DropdownMenuContent>
          </DropdownMenu>
          {chips}
        </div>
        <div className="aui-composer-action-wrapper flex shrink-0 items-center gap-1.5">
          {running ? (
            <>
              {canSend ? (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-[7px] px-2 text-muted-foreground"
                  onClick={onSend}
                >
                  {t("library.imagePage.queue")}
                </Button>
              ) : null}
              <TooltipIconButton
                tooltip={t("library.imagePage.stop")}
                side="top"
                type="button"
                variant="send"
                size="icon"
                disabled={running.stopping || !active}
                onClick={onStop}
                className="aui-composer-cancel ml-1 size-7 rounded-[7px]"
              >
                {running.stopping ? (
                  <Spinner className="size-3.5" />
                ) : (
                  <HugeiconsIcon icon={StopIcon} className="composer-glyph-snap size-3.5 fill-current" />
                )}
              </TooltipIconButton>
            </>
          ) : (
            <TooltipIconButton
              tooltip={t("library.imagePage.generate")}
              side="top"
              type="button"
              variant="send"
              size="icon"
              disabled={!canSend}
              onClick={onSend}
              data-testid="images-send"
              className="aui-composer-send ml-1 size-7 rounded-[7px] disabled:bg-muted disabled:text-muted-foreground disabled:opacity-100"
            >
              <ArrowUpIcon className="unsloth-send-icon aui-composer-send-icon size-[calc(18px*var(--ui-space-scale,1))] stroke-2" />
            </TooltipIconButton>
          )}
        </div>
      </div>
    </div>
  );
}

// A choice inside the box, beside the plus. Chosen ones are blue, like everything that is switched on.
const CHIP =
  "flex h-[calc(28px*var(--ui-space-scale,1))] min-w-0 shrink-0 cursor-pointer select-none items-center gap-1.5 rounded-md px-2 font-medium text-muted-foreground text-ui-13 tabular-nums transition-colors hover:bg-accent hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-accent data-[state=open]:text-foreground";
const CHIP_ICON = "size-[calc(15px*var(--ui-space-scale,1))] shrink-0";
const TILE =
  "flex cursor-pointer flex-col items-center gap-1.5 rounded-lg p-1 text-muted-foreground text-ui-12 transition-colors hover:bg-accent hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring aria-pressed:text-switched-on";
const PANEL = "unsloth-plus-menu w-[calc(336px*var(--ui-space-scale,1))] max-w-[calc(100vw-24px)] gap-0 p-3";
const PANEL_HEADING = "px-1 pb-2 font-medium text-muted-foreground text-ui-12";

export function StyleChip({ style, onStyle }: { style: ImageStyleId | null; onStyle: (style: ImageStyleId | null) => void }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const pick = (next: ImageStyleId | null) => {
    onStyle(next);
    setOpen(false);
  };
  const name = t("chatBackground.materialStyle");
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild={true}>
        <button type="button" title={name} className={cn(CHIP, style && "text-switched-on hover:text-switched-on data-[state=open]:text-switched-on")}>
          <HugeiconsIcon icon={PaintBoardIcon} strokeWidth={1.75} className={CHIP_ICON} />
          <span className="truncate @max-[26rem]:sr-only">{style ? t(`library.imagePage.style.${style}`) : name}</span>
        </button>
      </PopoverTrigger>
      <PopoverContent side="top" align="start" sideOffset={6} className={PANEL}>
        <div className="grid max-h-[min(56dvh,420px)] grid-cols-4 gap-1 overflow-y-auto">
          {STYLE_IDS.map((id) => (
            <button key={id} type="button" aria-pressed={style === id} onClick={() => pick(style === id ? null : id)} className={TILE}>
              <img
                src={`/image-styles/${id}.webp`}
                alt=""
                loading="lazy"
                decoding="async"
                className={cn(
                  "aspect-square w-full rounded-md bg-muted object-cover",
                  style === id && "ring-2 ring-switched-on ring-offset-2 ring-offset-popover",
                )}
              />
              <span className="w-full truncate text-center">{t(`library.imagePage.style.${id}`)}</span>
            </button>
          ))}
        </div>
        {style ? (
          <Button type="button" variant="ghost" size="sm" className="mt-2 w-full text-muted-foreground" onClick={() => pick(null)}>
            {t("library.imagePage.noStyle")}
          </Button>
        ) : null}
      </PopoverContent>
    </Popover>
  );
}

/** The ratio itself, drawn. */
function RatioShape({ ratio, className }: { ratio: number; className?: string }) {
  const wide = ratio >= 1;
  const short = `${Math.max(38, Math.round((wide ? 1 / ratio : ratio) * 100))}%`;
  return (
    <span aria-hidden="true" className={cn("flex items-center justify-center", className)}>
      <span
        className="rounded-[2px] border-[1.5px] border-current"
        style={wide ? { width: "100%", height: short } : { width: short, height: "100%" }}
      />
    </span>
  );
}

const COUNTS = [1, 2, 3, 4, 6, 8];

/** One window for the shape and the number of images. */
export function ShapeChip({
  size,
  onRatio,
  onCustomSize,
  count,
  onCount,
}: {
  /** Absent where the image that is worked on gives the size. */
  size: { width: number; height: number } | null;
  onRatio: (key: string, portrait: boolean) => void;
  onCustomSize: () => void;
  /** All images one press makes: the batch times the runs. */
  count: number;
  onCount: (count: number) => void;
}) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const portrait = size !== null && size.height > size.width;
  const chosen = size ? ratioKey(size.width, size.height) : null;
  const ratios = Object.entries(ASPECT_RATIOS).map(([key, [long, short]]) => ({
    key,
    name: portrait ? `${short}:${long}` : key,
    ratio: portrait ? short / long : long / short,
  }));
  const counts = COUNTS.includes(count) ? COUNTS : [...COUNTS, count].sort((a, b) => a - b);
  const name = size ? t("library.imagePage.ratio") : t("library.imagePage.count");
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild={true}>
        <button type="button" title={name} data-testid="images-shape" className={CHIP}>
          {size ? (
            <>
              <RatioShape ratio={size.width / size.height} className={CHIP_ICON} />
              <span>{ratioName(size.width, size.height)}</span>
              <span aria-hidden="true">·</span>
            </>
          ) : null}
          <span>{size ? <span aria-label={imageCountLabel(count, t)}>{count}</span> : imageCountLabel(count, t)}</span>
        </button>
      </PopoverTrigger>
      <PopoverContent side="top" align="start" sideOffset={6} className={PANEL}>
        {size ? (
          <div className="mb-3 border-border/60 border-b pb-3">
            <div className="flex items-start justify-between gap-3">
              <p className={PANEL_HEADING}>{t("library.imagePage.ratio")}</p>
              <span className="pe-1 text-muted-foreground text-ui-12 tabular-nums">
                {size.width} × {size.height}
              </span>
            </div>
            <SegmentedControl
              size="compact"
              ariaLabel={t("library.imagePage.ratio")}
              value={portrait ? "portrait" : "landscape"}
              onValueChange={(next) => onRatio(chosen ?? "3:2", next === "portrait")}
              options={[
                { value: "landscape", label: t("library.imagePage.landscape"), disabled: chosen === "1:1" },
                { value: "portrait", label: t("settings.characters.avatarPortrait"), disabled: chosen === "1:1" },
              ]}
            />
            <div className="mt-2 grid grid-cols-5 gap-1">
              {ratios.map((one) => (
                <button
                  key={one.key}
                  type="button"
                  aria-pressed={one.key === chosen}
                  onClick={() => onRatio(one.key, portrait)}
                  className={cn(TILE, "gap-2 py-2.5 tabular-nums aria-pressed:bg-switched-on/10")}
                >
                  <RatioShape ratio={one.ratio} className="size-[calc(28px*var(--ui-space-scale,1))]" />
                  {one.name}
                </button>
              ))}
            </div>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="mt-1.5 w-full text-muted-foreground"
              onClick={() => {
                setOpen(false);
                onCustomSize();
              }}
            >
              {t("library.imagePage.customSize")}
            </Button>
          </div>
        ) : null}
        <p className={PANEL_HEADING}>{t("library.imagePage.count")}</p>
        <div className="flex gap-1">
          {counts.map((one) => (
            <button
              key={one}
              type="button"
              aria-label={imageCountLabel(one, t)}
              aria-pressed={one === count}
              onClick={() => onCount(one)}
              className="h-[calc(32px*var(--ui-space-scale,1))] min-w-0 flex-1 cursor-pointer rounded-md bg-wash-5 text-foreground text-ui-13 tabular-nums transition-colors hover:bg-wash-10 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring aria-pressed:bg-switched-on/12 aria-pressed:text-switched-on"
            >
              {one}
            </button>
          ))}
        </div>
      </PopoverContent>
    </Popover>
  );
}

export interface ImageIdea {
  id: "photo" | "painting" | "poster" | "product" | "character" | "pixel";
  style: ImageStyleId | null;
  ratio: readonly [key: string, portrait: boolean];
}

const IDEAS: readonly ImageIdea[] = [
  { id: "photo", style: "photo", ratio: ["3:2", false] },
  { id: "painting", style: "watercolor", ratio: ["3:2", false] },
  { id: "poster", style: "poster", ratio: ["3:2", false] },
  { id: "product", style: "studio", ratio: ["3:2", false] },
  { id: "character", style: "render", ratio: ["3:2", false] },
  { id: "pixel", style: "pixel", ratio: ["3:2", false] },
];

/** For an empty page: a press writes the words into the box and sets the style the example was made with. */
export function PromptIdeas({ onPick }: { onPick: (prompt: string, idea: ImageIdea) => void }) {
  const t = useT();
  return (
    <ul className="grid grid-cols-3 gap-3 @max-[40rem]:grid-cols-2">
      {IDEAS.map((idea) => {
        const words = t(`library.imagePage.idea.${idea.id}`);
        return (
          <li key={idea.id}>
            <button
              type="button"
              onClick={() => onPick(words, idea)}
              className="group flex size-full cursor-pointer flex-col gap-2 rounded-lg p-1.5 text-start text-muted-foreground text-ui-13 leading-snug transition-colors hover:bg-wash-5 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              <img src={`/image-ideas/${idea.id}.webp`} alt="" decoding="async" className="aspect-[3/2] w-full rounded-md bg-muted object-cover" />
              <span className="line-clamp-2 px-0.5 pb-0.5">{words}</span>
            </button>
          </li>
        );
      })}
    </ul>
  );
}
