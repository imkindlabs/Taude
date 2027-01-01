// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import {
  ClipboardPasteIcon,
  ImageAdd02Icon,
  Image02Icon,
  LighthouseIcon,
  MountainIcon,
  PerfumeIcon,
  PlusSignIcon,
  SparklesIcon,
  Train01Icon,
  Upload01Icon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { ArrowUpIcon } from "lucide-react";
import { type ClipboardEvent, type ReactNode, type Ref, useLayoutEffect, useRef } from "react";
import { flushSync } from "react-dom";
import { TooltipIconButton } from "@/components/assistant-ui/tooltip-icon-button";
import { DeferredTextarea } from "@/components/deferred-textarea";
import { ASPECT_RATIOS } from "@/components/media-size-controls";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Spinner } from "@/components/ui/spinner";
import { isImeComposing } from "@/features/settings";
import { useT } from "@/i18n";
import { StopIcon } from "@/lib/media-control-icons";
import { cn } from "@/lib/utils";
import { type SizeLimits, sizeForRatio } from "./image-size";
import { imageCountLabel } from "./lib/image-wall";

const MENU_ICON = "size-icon";

/** The chat's message box, for an image: what is written here is the same prompt the form holds. */
export function ImagePromptBox({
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
}: {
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
          aria-label={t("library.imagePage.describe")}
          placeholder={t("library.imagePage.describe")}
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
            <DropdownMenuContent side="bottom" align="start" sideOffset={6} className="unsloth-plus-menu w-64">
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

// The row of choices under the chat's message box.
export const FOOT_BUTTON =
  "flex h-[calc(24px*var(--ui-space-scale,1))] min-w-0 shrink-0 cursor-pointer select-none items-center gap-1.5 rounded-md px-2 font-medium text-muted-foreground text-ui-13 tabular-nums transition-colors hover:bg-accent hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-accent data-[state=open]:text-foreground";
const FOOT_ICON = "size-[calc(14px*var(--ui-space-scale,1))] shrink-0";

/** The ratio itself, drawn small. */
function RatioShape({ ratio }: { ratio: number }) {
  const wide = ratio >= 1;
  const short = `${Math.max(38, Math.round((wide ? 1 / ratio : ratio) * 100))}%`;
  return (
    <span aria-hidden="true" className={cn("flex items-center justify-center", FOOT_ICON)}>
      <span
        className="rounded-[2px] border-[1.5px] border-current"
        style={wide ? { width: "100%", height: short } : { width: short, height: "100%" }}
      />
    </span>
  );
}

const RATIOS = Object.entries(ASPECT_RATIOS).flatMap(([key, [long, short]]) => [
  { id: key, key, portrait: false, ratio: long / short },
  ...(long === short ? [] : [{ id: `${short}:${long}`, key, portrait: true, ratio: short / long }]),
]);
const COUNTS = [1, 2, 3, 4, 6, 8];

export function ImagePromptFooter({
  width,
  height,
  limits,
  onRatio,
  onCustomSize,
  count,
  onCount,
  preset,
  hint,
}: {
  width: number;
  height: number;
  limits: SizeLimits;
  onRatio: (key: string, portrait: boolean) => void;
  onCustomSize: () => void;
  /** All images one press makes: the batch times the runs. */
  count: number;
  onCount: (count: number) => void;
  preset: ReactNode;
  /** What the loaded model says about its prompts. */
  hint?: ReactNode;
}) {
  const t = useT();
  const ratios = RATIOS.map((one) => ({
    ...one,
    size: sizeForRatio(ASPECT_RATIOS[one.key], one.portrait, { width, height }, limits),
  }));
  // By the size itself: one that was stored or restored comes back without the ratio it was picked with.
  const shown = ratios.find(({ size }) => size.width === width && size.height === height);
  return (
    <div className="mt-[calc(8px*var(--ui-space-scale,1))] flex min-w-0 items-center gap-0.5 px-[calc(6px*var(--ui-space-scale,1))]">
      <DropdownMenu>
        <DropdownMenuTrigger asChild={true}>
          <button type="button" aria-label={t("library.imagePage.ratio")} title={t("library.imagePage.ratio")} className={FOOT_BUTTON}>
            <RatioShape ratio={width / height} />
            {shown?.id ?? t("library.imagePage.customSize")}
          </button>
        </DropdownMenuTrigger>
        <DropdownMenuContent side="bottom" align="start" sideOffset={6} className="unsloth-plus-menu w-56">
          <DropdownMenuRadioGroup
            value={shown?.id ?? ""}
            onValueChange={(id) => {
              const picked = ratios.find((one) => one.id === id);
              if (picked) onRatio(picked.key, picked.portrait);
            }}
          >
            {ratios.map(({ id, ratio, size }) => (
              <DropdownMenuRadioItem key={id} value={id} className="tabular-nums">
                <RatioShape ratio={ratio} />
                <span className="flex-1">{id}</span>
                <span className="text-muted-foreground text-ui-12">
                  {size.width} × {size.height}
                </span>
              </DropdownMenuRadioItem>
            ))}
          </DropdownMenuRadioGroup>
          <DropdownMenuSeparator />
          <DropdownMenuItem onSelect={onCustomSize}>{t("library.imagePage.customSize")}</DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
      <DropdownMenu>
        <DropdownMenuTrigger asChild={true}>
          <button type="button" aria-label={t("library.imagePage.count")} title={t("library.imagePage.count")} className={FOOT_BUTTON}>
            <HugeiconsIcon icon={Image02Icon} strokeWidth={1.75} className={FOOT_ICON} />
            {imageCountLabel(count, t)}
          </button>
        </DropdownMenuTrigger>
        <DropdownMenuContent side="bottom" align="start" sideOffset={6} className="unsloth-plus-menu w-44">
          <DropdownMenuRadioGroup value={String(count)} onValueChange={(value) => onCount(Number(value))}>
            {[...new Set([...COUNTS, count])]
              .sort((a, b) => a - b)
              .map((one) => (
                <DropdownMenuRadioItem key={one} value={String(one)} className="tabular-nums">
                  {imageCountLabel(one, t)}
                </DropdownMenuRadioItem>
              ))}
          </DropdownMenuRadioGroup>
        </DropdownMenuContent>
      </DropdownMenu>
      {preset}
      <span className="ms-auto flex min-w-0 items-center gap-1.5 ps-2 pe-1 text-muted-foreground text-ui-13 tabular-nums">
        {hint}
        <span className="truncate">
          {width} × {height}
        </span>
      </span>
    </div>
  );
}

/** For an empty page: a press only writes the words into the box. */
const IDEAS: readonly (readonly [IconSvgElement, "ideaPhoto" | "ideaPainting" | "ideaPoster" | "ideaProduct"])[] = [
  [LighthouseIcon, "ideaPhoto"],
  [MountainIcon, "ideaPainting"],
  [Train01Icon, "ideaPoster"],
  [PerfumeIcon, "ideaProduct"],
];

export function PromptIdeas({ onPick }: { onPick: (prompt: string) => void }) {
  const t = useT();
  return (
    <ul className="mt-[calc(20px*var(--ui-space-scale,1))] flex flex-col">
      {IDEAS.map(([icon, key]) => {
        const idea = t(`library.imagePage.${key}`);
        return (
          <li key={key}>
            <button
              type="button"
              onClick={() => onPick(idea)}
              className="flex w-full cursor-pointer items-center gap-3 rounded-md px-3 py-2.5 text-start text-ui-14 text-muted-foreground transition-colors hover:bg-wash-5 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-4 shrink-0" />
              {idea}
            </button>
          </li>
        );
      })}
    </ul>
  );
}
