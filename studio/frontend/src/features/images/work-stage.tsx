// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { ArrowRight02Icon, ImageAdd02Icon, ImageCropIcon, PlusSignIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { type ReactNode, useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import { ImageDropzone } from "@/components/image-dropzone";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { useT } from "@/i18n";
import { TrashIcon } from "@/lib/hugeicons-derived";
import { cn } from "@/lib/utils";
import type { GalleryImage } from "./api";
import { TRANSPARENCY_CHECKER } from "./edit-conditioning";
import type { WallRun } from "./image-wall";
import { openImageLabel } from "./lib/image-wall";

/** The largest box of this shape that fits the room it is given. */
export function FitBox({ ratio, children }: { ratio: number; children: ReactNode }) {
  const room = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(0);
  useLayoutEffect(() => {
    const element = room.current;
    if (!element) return;
    const measure = () => setWidth(Math.floor(Math.min(element.clientWidth, element.clientHeight * ratio)));
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [ratio]);
  return (
    <div ref={room} className="flex size-full min-h-0 min-w-0 items-center justify-center overflow-hidden">
      <div className="relative shrink-0" style={{ width, height: width / ratio }}>
        {width > 0 ? children : null}
      </div>
    </div>
  );
}

/** The image that is worked on, as large as the page allows. */
export function PlainSource({ src, ratio, alt }: { src: string; ratio: number; alt: string }) {
  return (
    <FitBox ratio={ratio}>
      <img src={src} alt={alt} draggable={false} style={TRANSPARENCY_CHECKER} className="size-full rounded-lg object-contain" />
    </FitBox>
  );
}

export type Sides = { left: boolean; right: boolean; top: boolean; bottom: boolean };

/** The image inside the canvas it will get, so the new edges can be seen before they are made. */
export function ExtendedSource({
  src,
  ratio,
  sides,
  percent,
  alt,
}: {
  src: string;
  ratio: number;
  sides: Sides;
  percent: number;
  alt: string;
}) {
  const more = (on: boolean) => (on ? percent / 100 : 0);
  const wide = 1 + more(sides.left) + more(sides.right);
  const high = 1 + more(sides.top) + more(sides.bottom);
  return (
    <FitBox ratio={(ratio * wide) / high}>
      <div className="size-full rounded-lg border-[1.5px] border-switched-on border-dashed bg-wash-5" />
      <img
        src={src}
        alt={alt}
        draggable={false}
        style={{
          left: `${(more(sides.left) / wide) * 100}%`,
          top: `${(more(sides.top) / high) * 100}%`,
          width: `${100 / wide}%`,
          height: `${100 / high}%`,
        }}
        className="absolute object-cover"
      />
    </FitBox>
  );
}

const TOOL = "h-7 rounded-md px-2 text-muted-foreground";

export function SourceTools({ onCrop, onReplace, onRemove }: { onCrop: () => void; onReplace: () => void; onRemove: () => void }) {
  const t = useT();
  const tools: readonly (readonly [IconSvgElement, string, () => void])[] = [
    [ImageCropIcon, t("library.imagePage.crop"), onCrop],
    [ImageAdd02Icon, t("chatBackground.replace"), onReplace],
    [TrashIcon, t("chatBackground.remove"), onRemove],
  ];
  return tools.map(([icon, label, run]) => (
    <Button key={label} type="button" variant="ghost" size="sm" aria-label={label} title={label} className={TOOL} onClick={run}>
      <HugeiconsIcon icon={icon} strokeWidth={1.75} data-icon="inline-start" className="size-3.5" />
      <span className="@max-[40rem]/pane:sr-only">{label}</span>
    </Button>
  ));
}

/** Small images of the user's own, to press. */
function OwnImages({
  images,
  thumbs,
  observe,
  onUse,
  className,
}: {
  images: readonly GalleryImage[];
  thumbs: Readonly<Record<string, string>>;
  observe: (root: HTMLElement) => (() => void) | undefined;
  onUse: (image: GalleryImage) => void;
  className: string;
}) {
  const t = useT();
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (root.current) return observe(root.current);
  }, [observe]);
  return (
    <div ref={root} className={className}>
      {images.map((image) => (
        <button
          key={image.id}
          type="button"
          data-image-id={image.id}
          aria-label={openImageLabel(t, image.prompt)}
          title={image.prompt || undefined}
          onClick={() => onUse(image)}
          className="aspect-square min-w-0 shrink-0 cursor-pointer overflow-hidden rounded-md bg-muted outline-none transition-opacity hover:opacity-80 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background"
        >
          {thumbs[image.id] ? <img src={thumbs[image.id]} alt="" draggable={false} decoding="async" className="size-full object-cover" /> : null}
        </button>
      ))}
    </div>
  );
}

interface OwnImagesProps {
  images: readonly GalleryImage[];
  thumbs: Readonly<Record<string, string>>;
  observe: (root: HTMLElement) => (() => void) | undefined;
  onUse: (image: GalleryImage) => void;
}

// Enough to find a recent one; the whole collection is under Create.
const PICKER_IMAGES = 24;

/** Nothing to work on yet: a file, or one of the images that were made here. */
export function SourcePicker({ onSource, ...own }: OwnImagesProps & { onSource: (dataUrl: string | null) => void }) {
  const t = useT();
  return (
    <div className="hover-scrollbar mx-auto flex size-full max-w-[calc(720px*var(--ui-space-scale,1))] flex-col justify-center gap-6 overflow-y-auto">
      <ImageDropzone
        value={null}
        onChange={onSource}
        label={t("library.imagePage.dropSource")}
        className="h-[calc(190px*var(--ui-space-scale,1))] shrink-0 rounded-lg text-ui-14"
      />
      {own.images.length > 0 ? (
        <section className="min-h-0">
          <h3 className="pb-2 font-medium text-muted-foreground text-ui-13">{t("library.imagePage.yourImages")}</h3>
          <OwnImages
            {...own}
            images={own.images.slice(0, PICKER_IMAGES)}
            className="grid grid-cols-[repeat(auto-fill,minmax(calc(80px*var(--ui-space-scale,1)),1fr))] gap-1.5 p-0.5"
          />
        </section>
      ) : null}
    </div>
  );
}

const FIGURE = "relative h-full min-w-[calc(140px*var(--ui-space-scale,1))] flex-1";

/** Several images that go into one: numbered, side by side, with a place for the next. */
export function SourceSet({
  first,
  extras,
  word,
  numberOf,
  canAdd,
  onAdd,
  onExtra,
  ...own
}: OwnImagesProps & {
  /** The image that is edited, or the main reference. */
  first: ReactNode;
  /** The others; an empty one waits for its image. */
  extras: readonly string[];
  /** What the model calls its inputs: "Image" or "Picture". */
  word: string;
  numberOf: (at: number) => number;
  canAdd: boolean;
  onAdd: () => void;
  onExtra: (at: number, dataUrl: string | null) => void;
}) {
  const t = useT();
  const remove = t("chatBackground.remove");
  const caption = (number: number) => (
    <figcaption className="absolute start-1.5 bottom-1.5 rounded-md bg-black/60 px-1.5 py-0.5 text-ui-12 text-white">
      {word} {number}
    </figcaption>
  );
  return (
    <div className="flex size-full min-h-0 flex-col gap-3">
      <div className="hover-scrollbar flex min-h-0 flex-1 items-center gap-3 overflow-x-auto">
        <figure className={FIGURE}>
          {first}
          {extras.length > 0 ? caption(1) : null}
        </figure>
        {extras.map((src, at) => (
          // By place: an image is replaced in its slot, and the prompt calls it by that number.
          <figure key={at} className={cn(FIGURE, "flex items-center justify-center")}>
            {src ? (
              <img src={src} alt="" draggable={false} style={TRANSPARENCY_CHECKER} className="max-h-full max-w-full rounded-lg object-contain" />
            ) : (
              <ImageDropzone
                value={null}
                onChange={(next) => onExtra(at, next)}
                label={t("library.imagePage.dropSource")}
                className="h-[calc(190px*var(--ui-space-scale,1))] rounded-lg"
              />
            )}
            {caption(numberOf(at))}
            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label={`${remove}: ${word} ${numberOf(at)}`}
              title={remove}
              onClick={() => onExtra(at, null)}
              className="absolute end-1.5 bottom-1.5 size-7 rounded-md bg-black/60 text-white hover:bg-black/80 hover:text-white dark:hover:bg-black/80"
            >
              <HugeiconsIcon icon={TrashIcon} className="size-3.5" />
            </Button>
          </figure>
        ))}
        {canAdd && !extras.includes("") ? (
          <Button
            type="button"
            variant="secondary"
            onClick={onAdd}
            className="h-[calc(96px*var(--ui-space-scale,1))] shrink-0 flex-col gap-1.5 rounded-lg px-4 text-muted-foreground"
          >
            <HugeiconsIcon icon={PlusSignIcon} className="size-4" />
            {t("library.imagePage.addImage")}
          </Button>
        ) : null}
      </div>
      {own.images.length > 0 && extras.includes("") ? (
        <OwnImages
          {...own}
          images={own.images.slice(0, PICKER_IMAGES)}
          className="hover-scrollbar flex shrink-0 gap-1.5 overflow-x-auto p-0.5 [&>button]:size-[calc(52px*var(--ui-space-scale,1))]"
        />
      ) : null}
    </div>
  );
}

function RunLine({ run }: { run: WallRun }) {
  return (
    <div
      role="status"
      className="absolute inset-x-0 bottom-3 mx-auto w-[calc(260px*var(--ui-space-scale,1))] max-w-[calc(100%-24px)] overflow-hidden rounded-lg bg-black/60 text-white"
    >
      <p className="truncate px-3 pt-2 pb-2.5 text-center text-ui-12 tabular-nums">{[run.title, run.step].filter(Boolean).join(" · ")}</p>
      <div className="h-[calc(3px*var(--ui-space-scale,1))] bg-white/20">
        <div
          className="h-full bg-switched-on transition-[width] duration-300 motion-reduce:transition-none"
          style={{ width: `${run.percent ?? 0}%` }}
        />
      </div>
    </div>
  );
}

const STRIP_TILE =
  "size-[calc(52px*var(--ui-space-scale,1))] shrink-0 cursor-pointer overflow-hidden rounded-md bg-muted outline-none focus-visible:ring-2 focus-visible:ring-ring aria-pressed:ring-2 aria-pressed:ring-switched-on aria-pressed:ring-offset-2 aria-pressed:ring-offset-background";

/** Every mode that starts from an image: it stands large in the middle, and its result takes its place. */
export function WorkStage({
  name,
  hint,
  source,
  tools,
  picker,
  canvas,
  run,
  results,
  result,
  resultSrc,
  thumbs,
  observe,
  onShow,
  onContinue,
  onOpen,
}: {
  name: string;
  hint: string;
  source: string | null;
  /** Crop, replace, remove. */
  tools: ReactNode;
  picker: ReactNode;
  /** The source the way this mode shows it: to paint on, with its new edges, or plain. */
  canvas: ReactNode;
  run: WallRun | null;
  /** What was made from this source, newest first. */
  results: readonly GalleryImage[];
  /** The one on show; null shows the source. */
  result: GalleryImage | null;
  resultSrc: string | undefined;
  thumbs: Readonly<Record<string, string>>;
  observe: (root: HTMLElement) => (() => void) | undefined;
  onShow: (id: string | null) => void;
  onContinue: (image: GalleryImage) => void;
  onOpen: (image: GalleryImage) => void;
}) {
  const t = useT();
  const heading = useId();
  const strip = useRef<HTMLDivElement>(null);
  const shown = run === null ? result : null;
  const shownSrc = shown ? (resultSrc ?? thumbs[shown.id]) : undefined;
  const count = source && run === null ? results.length : 0;
  useEffect(() => {
    if (count > 0 && strip.current) return observe(strip.current);
  }, [count, observe]);
  const original = t("library.imagePage.original");
  return (
    <section
      aria-labelledby={heading}
      data-testid="images-work"
      className="flex min-h-0 flex-1 flex-col px-[calc(20px*var(--ui-space-scale,1))] pt-[calc(10px*var(--ui-space-scale,1))]"
    >
      <header className="flex min-h-[calc(32px*var(--ui-space-scale,1))] shrink-0 items-center gap-3">
        <h2 id={heading} className="shrink-0 font-medium text-foreground text-ui-14">
          {name}
        </h2>
        <p className="min-w-0 flex-1 truncate text-muted-foreground text-ui-13 tabular-nums">{hint}</p>
        {shown ? (
          <div className="flex shrink-0 items-center gap-0.5">
            <Button type="button" variant="ghost" size="sm" className={TOOL} onClick={() => onOpen(shown)}>
              {t("library.imagePage.details")}
            </Button>
            <Button type="button" variant="ghost" size="sm" className={TOOL} onClick={() => onContinue(shown)}>
              {t("library.imagePage.continueWith")}
              <HugeiconsIcon icon={ArrowRight02Icon} strokeWidth={1.75} data-icon="inline-end" className="size-3.5 rtl:-scale-x-100" />
            </Button>
          </div>
        ) : source ? (
          <div className="flex shrink-0 items-center gap-0.5">{tools}</div>
        ) : null}
      </header>
      <div className="relative min-h-0 flex-1 py-[calc(12px*var(--ui-space-scale,1))]">
        {/* Kept while a result is on show, so what was painted is still there afterwards. */}
        {source ? <div className={cn("size-full", (shown || run?.preview) && "invisible")}>{canvas}</div> : picker}
        {shown ? (
          <div className="absolute inset-0 py-[calc(12px*var(--ui-space-scale,1))]">
            {shownSrc ? (
              <PlainSource src={shownSrc} ratio={shown.width / shown.height} alt={shown.prompt} />
            ) : (
              <div className="flex size-full items-center justify-center">
                <Spinner className="size-5 text-muted-foreground" />
              </div>
            )}
          </div>
        ) : null}
        {run ? (
          <div className="absolute inset-0 py-[calc(12px*var(--ui-space-scale,1))]">
            {run.preview ? <PlainSource src={run.preview} ratio={run.ratio} alt="" /> : null}
            <RunLine run={run} />
          </div>
        ) : null}
      </div>
      {source && count > 0 ? (
        <div ref={strip} className="hover-scrollbar mx-auto flex max-w-full shrink-0 gap-2 overflow-x-auto p-1 pb-3">
          <button
            type="button"
            aria-pressed={shown === null}
            aria-label={original}
            title={original}
            onClick={() => onShow(null)}
            className={cn(STRIP_TILE, "relative me-1")}
          >
            <img src={source} alt="" draggable={false} className="size-full object-cover" />
            <span className="absolute inset-x-0 bottom-0 truncate bg-black/60 px-1 text-center text-ui-10 text-white">{original}</span>
          </button>
          {results.map((image) => (
            <button
              key={image.id}
              type="button"
              data-image-id={image.id}
              aria-pressed={image.id === shown?.id}
              aria-label={openImageLabel(t, image.prompt)}
              onClick={() => onShow(image.id)}
              className={STRIP_TILE}
            >
              {thumbs[image.id] ? <img src={thumbs[image.id]} alt="" draggable={false} className="size-full object-cover" /> : null}
            </button>
          ))}
        </div>
      ) : null}
    </section>
  );
}
