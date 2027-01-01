// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// Relative with .ts: the node tests import this file and cannot resolve @/.
import { shortPrompt } from "../../../lib/prompt-text.ts";
import type { TranslationKey } from "../../../i18n/messages.ts";
import type { InterpolationValues } from "../../../i18n/types.ts";
import { type DateBucket, dateBucket, dateBucketKey } from "../../library/chats/model.ts";
import type { WorkflowId } from "../workflows.ts";

type Translate = (key: TranslationKey, values?: InterpolationValues) => string;

/** "work" is the stage of every workflow that starts from an image. */
export type ImagesView = "work" | "wall" | "image";

export function imagesView(workflow: WorkflowId, opened: boolean, hasImage: boolean): ImagesView {
  if (opened && hasImage) return "image";
  return workflow === "create" ? "wall" : "work";
}

export interface WallGroup<T> {
  key: string;
  /** null: the pinned images, which stand above the days. */
  bucket: DateBucket | null;
  items: T[];
}

/** Pinned images, then one group per day, newest first. `running` keeps a place for today's next image. */
export function groupImages<T extends { created_at: number; pinned?: boolean | null }>(
  images: readonly T[],
  { running = false, now = Date.now() }: { running?: boolean; now?: number } = {},
): WallGroup<T>[] {
  const pinned: WallGroup<T> = { key: "pinned", bucket: null, items: [] };
  const days = new Map<string, { group: WallGroup<T>; latest: number }>();
  const dayOf = (at: number) => {
    const bucket = dateBucket(at, now);
    const key = dateBucketKey(bucket);
    let day = days.get(key);
    if (!day) {
      day = { group: { key, bucket, items: [] }, latest: at };
      days.set(key, day);
    }
    day.latest = Math.max(day.latest, at);
    return day.group;
  };
  if (running) dayOf(now);
  for (const image of images) {
    (image.pinned ? pinned : dayOf(image.created_at * 1000)).items.push(image);
  }
  const sorted = [...days.values()].sort((a, b) => b.latest - a.latest).map(({ group }) => group);
  return pinned.items.length > 0 ? [pinned, ...sorted] : sorted;
}

export interface WallBox {
  left: number;
  top: number;
  width: number;
  height: number;
}

export const WALL_GAP = 6;
// Past these an image is cut to fit, or one panorama would make a row of slivers.
const NARROWEST = 0.4;
const WIDEST = 4;
// A last row this close to full is stretched, so it does not miss the edge by a little.
const NEARLY_FULL = 1.2;

export function wallRowHeight(width: number): number {
  return Math.min(240, Math.max(150, width / 5));
}

/** Rows of one height, edge to edge, each image in its own proportions. The last row is not stretched. */
export function justifyRows(
  ratios: readonly number[],
  width: number,
  target: number = wallRowHeight(width),
  gap: number = WALL_GAP,
): { boxes: WallBox[]; height: number } {
  const boxes: WallBox[] = [];
  if (width <= 0 || ratios.length === 0) return { boxes, height: 0 };
  const shown = ratios.map((ratio) =>
    Number.isFinite(ratio) && ratio > 0 ? Math.min(WIDEST, Math.max(NARROWEST, ratio)) : 1,
  );
  let start = 0;
  let sum = 0;
  let top = 0;
  const fit = (count: number, ratioSum: number) => (width - gap * (count - 1)) / ratioSum;
  const close = (end: number, height: number) => {
    let left = 0;
    for (let at = start; at < end; at++) {
      boxes.push({ left, top, width: shown[at] * height, height });
      left += shown[at] * height + gap;
    }
    top += height + gap;
    start = end;
    sum = 0;
  };
  for (let at = 0; at < shown.length; at++) {
    const count = at - start + 1;
    const withIt = fit(count, sum + shown[at]);
    if (withIt < target && count > 1) {
      const without = fit(count - 1, sum);
      if (without - target < target - withIt) close(at, without);
    }
    sum += shown[at];
    const height = fit(at - start + 1, sum);
    if (height <= target) close(at + 1, height);
  }
  if (start < shown.length) {
    const height = fit(shown.length - start, sum);
    close(shown.length, height <= target * NEARLY_FULL ? height : target);
  }
  return { boxes, height: top - gap };
}

// Tried one after the other until the last row is well filled.
const OTHER_HEIGHTS = [1, 0.85, 0.72, 1.25, 1.5];
const WELL_FILLED = 0.6;

/** The same for the few images of one request: rather a little smaller or larger than one left alone below the others. */
export function balancedRows(ratios: readonly number[], width: number, target: number): { boxes: WallBox[]; height: number } {
  let best: { boxes: WallBox[]; height: number } | null = null;
  let most = 0;
  for (const factor of OTHER_HEIGHTS) {
    const rows = justifyRows(ratios, width, target * factor);
    const last = rows.boxes.at(-1);
    if (!last || last.top === 0) return rows;
    const filled = (last.left + last.width) / width;
    if (filled >= WELL_FILLED) return rows;
    if (filled > most) {
      most = filled;
      best = rows;
    }
  }
  return best ?? justifyRows(ratios, width, target);
}

/** The image an arrow key leads to; null at either end. */
export function neighbourId(images: readonly { id: string }[], id: string, step: 1 | -1): string | null {
  const at = images.findIndex((image) => image.id === id);
  return at < 0 ? null : (images[at + step]?.id ?? null);
}

export interface RunStep {
  phase?: string | null;
  step: number;
  total_steps: number;
}

const PHASE_KEYS: Record<string, TranslationKey> = {
  enhance: "library.imagePage.runImproving",
  encode: "library.imagePage.runReading",
  decode: "library.imagePage.runFinishing",
};

export function runStepLabel(step: RunStep | null, t: Translate): string {
  const phase = step?.phase ? PHASE_KEYS[step.phase] : undefined;
  if (phase) return t(phase);
  // Step 0 is still running (the warm-up included), so no "Step 0" is shown.
  if (!step || step.step <= 0 || step.total_steps <= 0) return t("library.imagePage.runStarting");
  return t("library.imagePage.runStep", { step: step.step, total: step.total_steps });
}

export function imageCountLabel(count: number, t: Translate): string {
  return count === 1 ? t("library.imagePage.countOne") : t("library.imagePage.countMany", { count });
}

export function openImageLabel(t: Translate, prompt: string): string {
  const text = shortPrompt(prompt);
  return text ? t("library.viewer.openImageNamed", { prompt: text }) : t("library.viewer.openImage");
}
