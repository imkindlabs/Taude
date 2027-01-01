// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { Download01Icon, Edit03Icon, MoreVerticalIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useLayoutEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import "@/i18n/en/surfaces";
import { useT } from "@/i18n";
import { Copy01Icon } from "@/lib/copy-icon";
import { copyToClipboard } from "@/lib/copy-to-clipboard";
import { TrashIcon } from "@/lib/hugeicons-derived";
import { ReloadIcon } from "@/lib/reload-icon";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";
import type { GalleryImage } from "./api";
import { shortModelName } from "./lib/image-runs";
import { ratioName } from "./lib/image-shape";
import { splitStyle } from "./lib/image-styles";
import { typedPrompt } from "./lib/wordless";
import { WORKFLOW_TABS, recipeWorkflowTab } from "./workflows";

/** What a request's own buttons call. Read when one is pressed, like the tiles' actions. */
export interface RunActions {
  again: (image: GalleryImage) => void;
  editPrompt: (image: GalleryImage) => void;
  downloadAll: (images: readonly GalleryImage[]) => void;
  deleteAll: (images: readonly GalleryImage[]) => void;
}

/** A request's words, cut after four lines until they are pressed. */
function RunPrompt({ text }: { text: string }) {
  const words = useRef<HTMLParagraphElement>(null);
  const [cut, setCut] = useState(false);
  const [open, setOpen] = useState(false);
  useLayoutEffect(() => {
    const element = words.current;
    if (!element || open) return;
    const measure = () => setCut(element.scrollHeight > element.clientHeight + 1);
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [open]);
  const line = (
    <p
      ref={words}
      dir="auto"
      className={cn("whitespace-pre-wrap break-words text-start text-foreground text-ui-14 leading-snug", !open && "line-clamp-4")}
    >
      {text}
    </p>
  );
  if (!cut && !open) return line;
  return (
    <button
      type="button"
      aria-expanded={open}
      onClick={() => setOpen(!open)}
      className="block w-full cursor-pointer rounded-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      {line}
    </button>
  );
}

/** Beside a request's images: its words, what made them, and what can be done with all of them. */
export function RunHead({
  images,
  runningPrompt,
  actions,
}: {
  images: readonly GalleryImage[];
  /** The words of a request that has no image yet. */
  runningPrompt: string;
  actions: { get: () => RunActions };
}) {
  const t = useT();
  const first = images[0];
  const { text: sent, style } = splitStyle(first ? first.prompt : runningPrompt);
  const text = typedPrompt(sent);
  const workflow = recipeWorkflowTab(first?.workflow);
  const mode = WORKFLOW_TABS.find((tab) => tab.id === workflow && workflow !== "create");
  const facts = first
    ? [
        mode ? t(mode.nameKey) : null,
        shortModelName(first.model),
        ratioName(first.width, first.height),
      ]
    : [];
  const shown = [...facts, style ? t(`library.imagePage.style.${style}`) : null].filter(Boolean).join(" · ");
  return (
    <div className="flex min-w-0 flex-col gap-2 pb-2">
      {text ? <RunPrompt text={text} /> : null}
      {shown ? <p className="break-words text-muted-foreground text-ui-12">{shown}</p> : null}
      {first ? (
        <div className="-ms-2 flex flex-wrap items-center gap-0.5">
          {/* The image an edit started from is not kept, so only a request made of words can run again. */}
          {workflow === "create" && first.prompt ? (
            <>
              <Button type="button" variant="ghost" size="sm" className="h-7 rounded-md px-2 text-muted-foreground" onClick={() => actions.get().again(first)}>
                <HugeiconsIcon icon={ReloadIcon} strokeWidth={1.75} data-icon="inline-start" className="size-3.5" />
                {t("browser.file.runAgain")}
              </Button>
              <Button type="button" variant="ghost" size="sm" className="h-7 rounded-md px-2 text-muted-foreground" onClick={() => actions.get().editPrompt(first)}>
                <HugeiconsIcon icon={Edit03Icon} strokeWidth={1.75} data-icon="inline-start" className="size-3.5" />
                {t("runSettings.systemPrompt.editTooltip")}
              </Button>
            </>
          ) : null}
          <DropdownMenu>
            <DropdownMenuTrigger asChild={true}>
              <Button type="button" variant="ghost" size="icon" aria-label={t("library.menu.moreActions")} title={t("library.menu.moreActions")} className="size-7 rounded-md text-muted-foreground">
                <HugeiconsIcon icon={MoreVerticalIcon} className="size-4" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="start" className="w-52">
              {first.prompt ? (
                <DropdownMenuItem
                  onSelect={() =>
                    void copyToClipboard(first.prompt).then((done) => done && toast.success(t("library.imagePage.copied")))
                  }
                >
                  <HugeiconsIcon icon={Copy01Icon} strokeWidth={1.75} className="size-icon" />
                  {t("library.imagePage.copyPrompt")}
                </DropdownMenuItem>
              ) : null}
              <DropdownMenuItem onSelect={() => actions.get().downloadAll(images)}>
                <HugeiconsIcon icon={Download01Icon} strokeWidth={1.75} className="size-icon" />
                {t("library.audio.downloadRun")}
              </DropdownMenuItem>
              <DropdownMenuSeparator />
              <DropdownMenuItem variant="destructive" onSelect={() => actions.get().deleteAll(images)}>
                <HugeiconsIcon icon={TrashIcon} strokeWidth={1.75} className="size-icon" />
                {t("library.imagePage.deleteAll")}
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      ) : null}
    </div>
  );
}
