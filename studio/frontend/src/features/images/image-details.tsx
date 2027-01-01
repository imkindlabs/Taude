// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import {
  ArrowLeft02Icon,
  Download01Icon,
  Edit03Icon,
  FolderOpenIcon,
  UndoIcon,
  ZoomInAreaIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { Shuffle } from "lucide-react";
import { type ComponentProps, type ReactNode, useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useLocale, useT } from "@/i18n";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { copyToClipboard } from "@/lib/copy-to-clipboard";
import { Copy01Icon } from "@/lib/copy-icon";
import { ExpandArrowsIcon } from "@/lib/expand-icons";
import { TrashIcon } from "@/lib/hugeicons-derived";
import { PaintbrushIcon } from "@/lib/paintbrush-icon";
import { Tick02Icon } from "@/lib/tick-icon";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";
import type { GalleryImage } from "./api";
import { hasEnhancedPrompt } from "./lib/prompt-enhance";
import type { WorkflowId } from "./workflows";

// The Activity column's row and section measures.
const ROW =
  "sidebar-nav-btn flex h-[calc(30px*var(--ui-space-scale,1))] w-full min-w-0 cursor-pointer items-center gap-[calc(8.5px*var(--ui-space-scale,1))] rounded-sm px-3 text-start text-ui-13 leading-ui-18 tracking-nav focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring disabled:pointer-events-none disabled:opacity-50";
const SECTION = "px-2 py-[calc(10px*var(--ui-space-scale,1))] [&+&]:border-t [&+&]:border-border/60";
const HEADING = "flex h-[calc(28px*var(--ui-space-scale,1))] items-center px-3 font-medium text-muted-foreground text-ui-12";

function Row({ icon, title, children, ...props }: ComponentProps<"button"> & { icon: ReactNode }) {
  return (
    // The title sits outside: a disabled button gets no pointer, and its reason must stay reachable.
    <div title={title}>
      <button type="button" {...props} className={ROW}>
        {icon}
        <span className="min-w-0 flex-1 truncate">{children}</span>
      </button>
    </div>
  );
}

const sign = (icon: IconSvgElement) => (
  <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-icon shrink-0" />
);

function CopyButton({ text, label }: { text: string; label: string }) {
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timer = window.setTimeout(() => setCopied(false), 1500);
    return () => window.clearTimeout(timer);
  }, [copied]);
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      onClick={() => void copyToClipboard(text).then((done) => setCopied(done))}
      className="flex size-[calc(22px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-nav-surface-hover hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
    >
      <HugeiconsIcon icon={copied ? Tick02Icon : Copy01Icon} strokeWidth={1.75} className={cn("size-3.5", copied && "text-switched-on")} />
    </button>
  );
}

function Fact({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex min-h-[calc(26px*var(--ui-space-scale,1))] items-center gap-3 px-3 text-ui-13">
      <dt className="shrink-0 text-muted-foreground">{label}</dt>
      <dd className="ms-auto flex min-w-0 items-center gap-1 tabular-nums">{children}</dd>
    </div>
  );
}

/** What belongs to the image that is open, in the manner of the chat's Activity column. */
export function ImageDetails({
  image,
  menu,
  recipe,
  time,
  variations,
  isEnabled,
  onWorkflow,
  onUseAgain,
  onDownload,
  onInfoStamp,
  infoStamp,
  reveal,
  onDelete,
}: {
  image: GalleryImage;
  /** The tile's "..." menu. */
  menu: ReactNode;
  /** Every setting the image was made with. */
  recipe: ReactNode;
  time: string | null;
  /** `blocked`: why this image cannot be varied now; null when it can. */
  variations: { blocked: string | null; hint: string; run: () => void };
  isEnabled: (workflow: WorkflowId) => boolean;
  onWorkflow: (workflow: WorkflowId) => void;
  onUseAgain: (improved: boolean) => void;
  onDownload: (format: "png" | "jpeg" | "webp") => void;
  onInfoStamp: () => void;
  infoStamp: boolean;
  /** Absent in a browser, which has no folder to show. */
  reveal?: { label: string; run: () => void };
  onDelete: () => void;
}) {
  const t = useT();
  const locale = useLocale();
  const [all, setAll] = useState(false);
  const [asking, setAsking] = useState<string | null>(null);
  const viaConnection = image.model_kind === "connection";
  const cannot = t("library.imagePage.notWithModel");
  const workflowRow = (workflow: WorkflowId, icon: IconSvgElement, label: string) => (
    <Row
      icon={sign(icon)}
      disabled={!isEnabled(workflow)}
      title={isEnabled(workflow) ? undefined : cannot}
      onClick={() => onWorkflow(workflow)}
    >
      {label}
    </Row>
  );
  return (
    <aside
      aria-label={t("library.imagePage.details")}
      data-testid="images-details"
      className="hover-scrollbar flex w-full shrink-0 flex-col border-border/60 border-t bg-panel-surface pb-3 font-heading text-panel-surface-fg @[46rem]/pane:w-[calc(300px*var(--ui-space-scale,1))] @[46rem]/pane:overflow-y-auto @[46rem]/pane:border-s @[46rem]/pane:border-t-0"
    >
      <section className={cn(SECTION, "pt-[calc(8px*var(--ui-space-scale,1))]")}>
        <div className={cn(HEADING, "h-[calc(32px*var(--ui-space-scale,1))] pe-1")}>
          <h2 className="flex-1">{t("library.imagePage.prompt")}</h2>
          {menu}
        </div>
        {image.prompt ? (
          <p
            dir="auto"
            className="hover-scrollbar mx-3 max-h-[calc(190px*var(--ui-space-scale,1))] select-text overflow-y-auto whitespace-pre-wrap break-words font-sans text-foreground text-ui-13 leading-ui-18"
          >
            {image.prompt}
          </p>
        ) : null}
        <div className="mt-2.5 flex flex-wrap gap-1.5 px-3">
          {image.prompt ? <CopyPrompt text={image.prompt} /> : null}
          <Button type="button" variant="secondary" size="sm" onClick={() => onUseAgain(false)}>
            <HugeiconsIcon icon={UndoIcon} strokeWidth={1.75} data-icon="inline-start" className="size-3.5" />
            {t("library.imagePage.useAgain")}
          </Button>
          {/* The caption that actually ran, with Enhance prompt off, so the run comes out the same. */}
          {image.prompt_enhancement === "applied" && hasEnhancedPrompt(image) ? (
            <Button type="button" variant="ghost" size="sm" onClick={() => onUseAgain(true)}>
              {t("library.imagePage.useImproved")}
            </Button>
          ) : null}
        </div>
      </section>
      <section className={SECTION}>
        {workflowRow("edit", Edit03Icon, t("library.chats.menu.edit"))}
        <Row
          icon={<Shuffle strokeWidth={1.75} className="size-icon shrink-0" />}
          disabled={variations.blocked !== null}
          title={variations.blocked ?? variations.hint}
          onClick={variations.run}
        >
          {t("library.imagePage.variations")}
        </Row>
        {workflowRow("upscale", ZoomInAreaIcon, t("library.imagePage.upscale"))}
        {workflowRow("extend", ExpandArrowsIcon, t("library.imagePage.extend"))}
        {workflowRow("inpaint", PaintbrushIcon, t("library.imagePage.inpaint"))}
      </section>
      <section className={SECTION}>
        <h2 className={HEADING}>{t("library.imagePage.details")}</h2>
        <dl>
          {image.model ? (
            <Fact label={t("library.chats.toolbar.model")}>
              <span className="truncate" title={image.model}>
                {image.model.split(/[\\/]/).pop()}
              </span>
            </Fact>
          ) : null}
          <Fact label={t("library.preview.size")}>
            {image.width} × {image.height}
          </Fact>
          {viaConnection ? null : (
            <>
              <Fact label={t("library.imagePage.seed")}>
                <CopyButton text={String(image.seed)} label={t("library.imagePage.copySeed")} />
                <span className="truncate">{image.seed}</span>
              </Fact>
              <Fact label={t("library.imagePage.steps")}>{image.steps}</Fact>
              <Fact label={t("library.imagePage.guidance")}>{image.guidance}</Fact>
            </>
          )}
          {time ? <Fact label={t("library.imagePage.time")}>{time}</Fact> : null}
          <Fact label={t("library.chats.list.created")}>
            <span className="truncate">
              {new Date(image.created_at * 1000).toLocaleString(locale, { dateStyle: "medium", timeStyle: "short" })}
            </span>
          </Fact>
        </dl>
        <button
          type="button"
          aria-expanded={all}
          onClick={() => setAll(!all)}
          className={cn(HEADING, "mt-1 w-full cursor-pointer gap-1.5 rounded-sm hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring")}
        >
          {t("library.imagePage.moreSettings")}
          <HugeiconsIcon
            icon={ChevronDownStandardIcon}
            className={cn("size-3.5 transition-transform", !all && "-rotate-90 rtl:rotate-90")}
          />
        </button>
        {all ? <div className="flex flex-col gap-2 px-3 pt-1 font-sans text-ui-12">{recipe}</div> : null}
      </section>
      <section className={SECTION}>
        <DropdownMenu>
          <DropdownMenuTrigger asChild={true}>
            <Row icon={sign(Download01Icon)}>{t("library.menu.download")}</Row>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="start" className="unsloth-plus-menu w-56">
            <DropdownMenuItem onSelect={() => onDownload("png")}>PNG</DropdownMenuItem>
            <DropdownMenuItem onSelect={() => onDownload("jpeg")}>JPEG</DropdownMenuItem>
            <DropdownMenuItem onSelect={() => onDownload("webp")}>WebP</DropdownMenuItem>
            <DropdownMenuSeparator />
            <DropdownMenuItem onSelect={onInfoStamp} className="justify-between gap-4">
              {t("library.imagePage.infoStamp")}
              <span className="text-muted-foreground text-ui-12">
                {t(infoStamp ? "settings.mcp.status.on" : "settings.general.notifications.frequency.off")}
              </span>
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
        {reveal ? (
          <Row icon={sign(FolderOpenIcon)} onClick={reveal.run}>
            {reveal.label}
          </Row>
        ) : null}
        {asking === image.id ? (
          <div className="flex min-h-[calc(30px*var(--ui-space-scale,1))] flex-wrap items-center gap-1.5 px-3 text-ui-13">
            <span className="min-w-0 flex-1">{t("library.imagePage.deleteAsk")}</span>
            <Button type="button" variant="ghost" size="xs" autoFocus onClick={() => setAsking(null)}>
              {t("common.cancel")}
            </Button>
            <Button type="button" variant="destructive" size="xs" onClick={onDelete}>
              {t("common.delete")}
            </Button>
          </div>
        ) : (
          <Row icon={sign(TrashIcon)} onClick={() => setAsking(image.id)}>
            {t("common.delete")}
          </Row>
        )}
      </section>
    </aside>
  );
}

function CopyPrompt({ text }: { text: string }) {
  const t = useT();
  return (
    <Button
      type="button"
      variant="secondary"
      size="sm"
      onClick={() => void copyToClipboard(text).then((done) => done && toast.success(t("library.imagePage.copied")))}
    >
      <HugeiconsIcon icon={Copy01Icon} strokeWidth={1.75} data-icon="inline-start" className="size-3.5" />
      {t("library.imagePage.copy")}
    </Button>
  );
}

/** The line above an open image: back to all of them. */
export function ImageTopBar({ onBack }: { onBack: () => void }) {
  const t = useT();
  return (
    <div className="flex shrink-0 items-center px-[calc(12px*var(--ui-space-scale,1))] pt-[calc(8px*var(--ui-space-scale,1))]">
      <Button type="button" variant="ghost" size="sm" className="text-muted-foreground" onClick={onBack}>
        <HugeiconsIcon icon={ArrowLeft02Icon} strokeWidth={1.75} data-icon="inline-start" className="size-4 rtl:rotate-180" />
        {t("library.imagePage.allImages")}
      </Button>
    </div>
  );
}
