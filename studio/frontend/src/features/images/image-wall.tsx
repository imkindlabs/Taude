// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { Edit03Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type DragEvent, memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { GalleryItemMenu, GalleryPinBadge } from "@/components/gallery-item-menu";
import { DropdownMenuItem } from "@/components/ui/dropdown-menu";
import { Spinner } from "@/components/ui/spinner";
import { useScrollFades } from "@/hooks/use-scroll-fades";
import { useLocale, useT } from "@/i18n";
import { isTauri } from "@/lib/api-base";
import { StarPointedIcon } from "@/lib/hugeicons-derived";
import { cn } from "@/lib/utils";
import type { GalleryImage } from "./api";
import { type RunActions, RunHead } from "./image-runs";
import { groupRuns } from "./lib/image-runs";
import { type WallBox, balancedRows, groupImages, justifyRows, openImageLabel } from "./lib/image-wall";

/** What a tile calls. Read when something is pressed, so new page closures never draw a tile again. */
export interface WallTileActions {
  open: (id: string) => void;
  tileProps: (id: string) => { onDragStart: (event: DragEvent<HTMLElement>) => void; onDragEnd: () => void };
  setMenuId: (id: string | null) => void;
  togglePin: (id: string, pinned: boolean) => void;
  archive: (id: string) => void;
  remove: (id: string) => void;
  download: (image: GalleryImage) => void;
  addToProject: (id: string, projectId: string) => Promise<{ already: boolean }>;
  toggleFavorite: (key: string) => void;
  editImage: (image: GalleryImage) => void;
}

export interface WallRun {
  /** Which of several runs this is; null for a single one. */
  title: string | null;
  step: string;
  /** 0 to 100; null while nothing is known yet. */
  percent: number | null;
  preview: string | undefined;
  ratio: number;
  prompt: string;
}

export type WallLayout = "runs" | "grid";

// The column of words beside a request's images, and the page width from which it stands beside and not above.
const HEAD_WIDTH = 236;
const HEAD_GAP = 24;
const HEAD_BESIDE = 620;

// Dark on any image, in both themes. No blur: fifty of them on one page would cost.
const CHIP = "bg-black/50 text-white";
const CHIP_BUTTON =
  "bg-black/50 text-white shadow-none backdrop-blur-none hover:bg-black/70 hover:text-white focus-visible:bg-black/70 aria-expanded:bg-black/70 aria-expanded:text-white dark:hover:bg-black/70 dark:focus-visible:bg-black/70";

const place = ({ left, top, width, height }: WallBox) => ({ insetInlineStart: left, top, width, height });

export function EditImageMenuItem({ onClick }: { onClick: () => void }) {
  const t = useT();
  return (
    <DropdownMenuItem onClick={onClick}>
      <HugeiconsIcon icon={Edit03Icon} strokeWidth={1.75} className="size-icon" />
      {t("library.menu.editImage")}
    </DropdownMenuItem>
  );
}

const WallTile = memo(function WallTile({
  image,
  src,
  box,
  menuOpen,
  active,
  favorite,
  dragging,
  actions,
}: {
  image: GalleryImage;
  src: string | undefined;
  box: WallBox;
  menuOpen: boolean;
  active: boolean;
  favorite: boolean;
  dragging: boolean;
  actions: { get: () => WallTileActions };
}) {
  const t = useT();
  const id = image.id;
  return (
    <div
      data-image-id={id}
      draggable={true}
      onDragStart={(event) => actions.get().tileProps(id).onDragStart(event)}
      onDragEnd={() => actions.get().tileProps(id).onDragEnd()}
      // Desktop only, as in the strip: a browser's own image menu works on these thumbnails.
      onContextMenu={(event) => {
        if (!isTauri || !event.currentTarget.contains(event.target as Node)) return;
        event.preventDefault();
        actions.get().setMenuId(id);
      }}
      style={place(box)}
      className={cn("absolute", dragging && "opacity-40")}
    >
      <button
        type="button"
        aria-label={openImageLabel(t, image.prompt)}
        onClick={() => actions.get().open(id)}
        className="block size-full cursor-pointer overflow-hidden rounded-lg bg-muted outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background"
      >
        {src ? <img src={src} alt="" draggable={false} decoding="async" className="size-full object-cover" /> : null}
      </button>
      {favorite || image.pinned ? (
        <div className="absolute start-1.5 bottom-1.5 flex items-center gap-1">
          {favorite ? (
            <span
              role="img"
              aria-label={t("library.list.favorite")}
              className={cn("flex size-5 items-center justify-center rounded-md", CHIP)}
            >
              <HugeiconsIcon icon={StarPointedIcon} className="size-3 [&_path]:fill-current" />
            </span>
          ) : null}
          {image.pinned ? (
            <GalleryPinBadge
              noun="image"
              className={cn("static size-5", CHIP_BUTTON)}
              onUnpin={() => actions.get().togglePin(id, false)}
            />
          ) : null}
        </div>
      ) : null}
      <div className="absolute end-1.5 top-1.5 flex">
        <GalleryItemMenu
          variant="overlay"
          alwaysShown={true}
          className={CHIP_BUTTON}
          noun="image"
          active={active}
          open={menuOpen}
          onOpenChange={(open) => actions.get().setMenuId(open ? id : null)}
          pinned={Boolean(image.pinned)}
          archived={Boolean(image.archived)}
          favorite={favorite}
          onToggleFavorite={() => actions.get().toggleFavorite(`image:${id}`)}
          onTogglePin={() => actions.get().togglePin(id, !image.pinned)}
          onToggleArchive={() => actions.get().archive(id)}
          onDelete={() => actions.get().remove(id)}
          onDownload={() => actions.get().download(image)}
          onAddToProject={(projectId) => actions.get().addToProject(id, projectId)}
          leadingItems={<EditImageMenuItem onClick={() => actions.get().editImage(image)} />}
        />
      </div>
    </div>
  );
});

function RunningTile({ run, box, onShown }: { run: WallRun; box: WallBox; onShown: (tile: HTMLElement) => void }) {
  const tile = useRef<HTMLDivElement>(null);
  const shown = useRef(onShown);
  useEffect(() => {
    if (tile.current) shown.current(tile.current);
  }, []);
  const words = [run.title, run.step].filter(Boolean).join(" · ");
  return (
    <div
      ref={tile}
      role="status"
      data-testid="images-running-tile"
      style={place(box)}
      className="absolute scroll-mt-10 overflow-hidden rounded-lg bg-muted"
    >
      {run.preview ? <img src={run.preview} alt="" className="size-full object-cover" /> : null}
      <span
        className={cn(
          "absolute max-w-[calc(100%-12px*var(--ui-space-scale,1))] truncate text-ui-12 tabular-nums",
          run.preview
            ? cn("start-1.5 bottom-2 rounded-md px-1.5 py-0.5", CHIP)
            : "inset-x-0 top-1/2 mx-auto -translate-y-1/2 px-2 text-center text-muted-foreground",
        )}
      >
        {words}
      </span>
      <div className="absolute inset-x-0 bottom-0 h-[calc(3px*var(--ui-space-scale,1))] bg-wash-10">
        <div
          className="h-full bg-switched-on transition-[width] duration-300 motion-reduce:transition-none"
          style={{ width: `${run.percent ?? 0}%` }}
        />
      </div>
    </div>
  );
}

/** All images, newest first, under their day: each request beside its words, or one plain grid. */
export function ImageWall({
  layout,
  images,
  run,
  thumbs,
  observe,
  actions,
  runActions,
  isFavorite,
  menuId,
  draggingId,
  active,
  hasMore,
  onMore,
  onRunShown,
  startAt,
  onScrollTo,
  focusOn,
}: {
  layout: WallLayout;
  images: readonly GalleryImage[];
  run: WallRun | null;
  thumbs: Readonly<Record<string, string>>;
  /** Loads a tile's thumbnail once it comes near; returns what stops it. */
  observe: (root: HTMLElement) => (() => void) | undefined;
  actions: { get: () => WallTileActions };
  runActions: { get: () => RunActions };
  isFavorite: (key: string) => boolean;
  menuId: string | null;
  draggingId: string | null;
  active: boolean;
  hasMore: boolean;
  onMore: () => void;
  onRunShown: (tile: HTMLElement) => void;
  /** Where the wall stood when an image was opened, so closing it lands there again. */
  startAt: () => number;
  onScrollTo: (top: number) => void;
  /** The image that was just closed: its tile takes the focus back. */
  focusOn: () => string | null;
}) {
  const t = useT();
  const locale = useLocale();
  const scroller = useRef<HTMLDivElement | null>(null);
  const rows = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(0);
  const { attach, onScroll, className: fade } = useScrollFades();
  const hold = useCallback(
    (element: HTMLDivElement | null) => {
      scroller.current = element;
      attach(element);
    },
    [attach],
  );

  useLayoutEffect(() => {
    const element = rows.current;
    if (!element) return;
    const measure = () => setWidth(element.clientWidth);
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  const running = run !== null;
  const ratio = run?.ratio ?? 1;
  const runningPrompt = run?.prompt ?? "";
  const beside = layout === "runs" && width >= HEAD_BESIDE;
  const groups = useMemo(
    () =>
      groupImages(images, { running }).map((group) => {
        const holdsRun = running && group.key === "today";
        const parts =
          layout === "runs"
            ? groupRuns(group.items, holdsRun ? runningPrompt : null)
            : [{ key: group.key, images: group.items, running: holdsRun }];
        const room = beside ? width - HEAD_WIDTH - HEAD_GAP : width;
        // A request's own images are what the page is about, so they stand larger than in the grid.
        const target = Math.min(280, Math.max(160, room / 3));
        return {
          ...group,
          parts: parts.map((part) => {
            const ratios = part.images.map((image) => image.width / image.height);
            const shown = part.running ? [ratio, ...ratios] : ratios;
            const placed = layout === "runs" ? balancedRows(shown, room, target) : justifyRows(shown, room);
            return {
              ...part,
              height: placed.height,
              runBox: part.running ? placed.boxes[0] : undefined,
              boxes: part.running ? placed.boxes.slice(1) : placed.boxes,
            };
          }),
        };
      }),
    [images, running, runningPrompt, ratio, width, layout, beside],
  );

  // Once the rows have their height: before that there is nothing to scroll.
  const placed = useRef(false);
  const first = useRef({ startAt, focusOn });
  useLayoutEffect(() => {
    const element = scroller.current;
    if (!element || width <= 0 || placed.current) return;
    placed.current = true;
    element.scrollTop = first.current.startAt();
    const id = first.current.focusOn();
    if (!id) return;
    element
      .querySelector<HTMLElement>(`[data-image-id="${CSS.escape(id)}"] button`)
      ?.focus({ preventScroll: true });
  }, [width]);

  const measured = width > 0;
  useEffect(() => {
    if (measured && scroller.current) return observe(scroller.current);
  }, [measured, observe]);

  const more = (element: HTMLElement) => {
    if (hasMore && element.scrollHeight - element.scrollTop - element.clientHeight < 800) onMore();
  };
  // A first page shorter than the window has nothing to scroll, so it asks for the next one itself.
  const latestMore = useRef(more);
  useEffect(() => {
    latestMore.current = more;
  });
  useEffect(() => {
    if (measured && scroller.current) latestMore.current(scroller.current);
  }, [measured, images.length, hasMore]);

  return (
    <div
      ref={hold}
      data-testid="images-wall"
      onScroll={(event) => {
        onScroll(event);
        onScrollTo(event.currentTarget.scrollTop);
        more(event.currentTarget);
      }}
      className={cn(
        "hover-scrollbar panel-scroll-fade min-h-0 flex-1 overflow-y-auto px-[calc(20px*var(--ui-space-scale,1))] pb-[calc(24px*var(--ui-space-scale,1))]",
        fade,
      )}
    >
      <div ref={rows}>
        {groups.map(({ key, bucket, parts }) => {
          const heading =
            bucket === null
              ? t("library.chats.toolbar.pinned")
              : bucket.kind === "older"
                ? new Date(bucket.year, bucket.month, 1).toLocaleDateString(locale, { month: "long", year: "numeric" })
                : t(`library.chats.groups.${bucket.kind}`);
          return (
            <section key={key} aria-label={heading}>
              <h2 className="pt-[calc(16px*var(--ui-space-scale,1))] pb-[calc(8px*var(--ui-space-scale,1))] font-medium text-muted-foreground text-ui-13">
                {heading}
              </h2>
              <div className="flex flex-col gap-[calc(28px*var(--ui-space-scale,1))]">
                {parts.map(({ key: part, images: items, boxes, height, runBox }) => (
                  <div
                    key={part}
                    data-testid={layout === "runs" ? "images-run" : undefined}
                    className={cn(beside && "grid")}
                    style={beside ? { gridTemplateColumns: `${HEAD_WIDTH}px minmax(0, 1fr)`, columnGap: HEAD_GAP } : undefined}
                  >
                    {layout === "runs" ? (
                      <RunHead images={items} runningPrompt={runningPrompt} actions={runActions} />
                    ) : null}
                    <div className="relative" style={{ height }}>
                      {run && runBox ? <RunningTile run={run} box={runBox} onShown={onRunShown} /> : null}
                      {measured
                        ? items.map((image, at) => (
                            <WallTile
                              key={image.id}
                              image={image}
                              src={thumbs[image.id]}
                              box={boxes[at]}
                              menuOpen={menuId === image.id}
                              active={active}
                              favorite={isFavorite(`image:${image.id}`)}
                              dragging={draggingId === image.id}
                              actions={actions}
                            />
                          ))
                        : null}
                    </div>
                  </div>
                ))}
              </div>
            </section>
          );
        })}
        {hasMore ? (
          <div className="flex justify-center pt-6">
            <Spinner className="size-4 text-muted-foreground" />
          </div>
        ) : null}
      </div>
    </div>
  );
}
