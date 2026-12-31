// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export type MarkTool = "pen" | "line" | "arrow" | "rectangle" | "ellipse" | "number" | "redact" | "text";

/** How a redaction looks. The brush paints over any shape; the others cover a box. */
export type CoverStyle = "solid" | "pixels" | "blur" | "brush";

/** In the picture's own pixels, so a mark lands in the same place at any zoom. */
export type Point = { x: number; y: number };

export interface Mark {
  tool: MarkTool;
  color: string;
  /** Line width in picture pixels. Text and numbers are sized from it. */
  width: number;
  points: Point[];
  text?: string;
  /** Redactions only. */
  cover?: CoverStyle;
  /** The two colours pixels and blur are mixed from. */
  tones?: [Tone, Tone];
  seed?: number;
}

export type Tone = [number, number, number];

/** Why flattening gave up, put into the language shown by the window. */
export const TOO_LARGE = "This picture is too large to draw on.";

/** Every step can be undone, clearing included. */
export interface History {
  past: Mark[][];
  marks: Mark[];
  future: Mark[][];
}

export const EMPTY: History = { past: [], marks: [], future: [] };

export const change = ({ past, marks }: History, next: Mark[]): History => ({
  past: [...past, marks],
  marks: next,
  future: [],
});

export function undo(history: History): History {
  const marks = history.past.at(-1);
  if (!marks) return history;
  return { past: history.past.slice(0, -1), marks, future: [history.marks, ...history.future] };
}

export function redo(history: History): History {
  const [marks, ...future] = history.future;
  if (!marks) return history;
  return { past: [...history.past, history.marks], marks, future };
}

export const THICKNESS = [1, 2, 4] as const;

/** As thick on a phone photo as on a small screenshot. */
export function lineWidth(level: number, size: { width: number; height: number }): number {
  return Math.max(1, (Math.max(size.width, size.height) / 500) * level);
}

/** With Shift held: straight lines at 45 degree steps, squares and circles. */
export function straightened(tool: MarkTool, from: Point, to: Point): Point {
  const dx = to.x - from.x;
  const dy = to.y - from.y;
  if (tool === "line" || tool === "arrow") {
    const angle = (Math.round(Math.atan2(dy, dx) / (Math.PI / 4)) * Math.PI) / 4;
    const length = Math.hypot(dx, dy);
    return { x: from.x + Math.cos(angle) * length, y: from.y + Math.sin(angle) * length };
  }
  const side = Math.max(Math.abs(dx), Math.abs(dy));
  return { x: from.x + side * (Math.sign(dx) || 1), y: from.y + side * (Math.sign(dy) || 1) };
}

/** Grown to whole pixels: a covered edge must not let a blended half pixel through. */
export function coveredBox(from: Point, to: Point): { x: number; y: number; width: number; height: number } {
  const x = Math.floor(Math.min(from.x, to.x));
  const y = Math.floor(Math.min(from.y, to.y));
  return {
    x,
    y,
    width: Math.ceil(Math.max(from.x, to.x)) - x,
    height: Math.ceil(Math.max(from.y, to.y)) - y,
  };
}

/** A click without a drag draws nothing, except for the tools that are placed with one. */
export function isDrawn({ tool, points, text, width, cover }: Mark): boolean {
  if (tool === "text") return Boolean(text?.trim());
  if (tool === "number" || tool === "pen") return points.length > 0;
  if (cover === "brush") return points.length > 0;
  const [from, to] = points;
  return Boolean(from && to) && Math.hypot(to.x - from.x, to.y - from.y) > width;
}

/** The next number: marks count up in the order they were placed. */
export const nextNumber = (marks: readonly Mark[]): string =>
  String(marks.filter(({ tool }) => tool === "number").length + 1);

const DARK_INK = "#111111";

/** Black on light colours, white on dark ones. */
export function inkOn(color: string): string {
  const [r, g, b] = [1, 3, 5].map((at) => Number.parseInt(color.slice(at, at + 2), 16));
  return r * 0.299 + g * 0.587 + b * 0.114 > 150 ? DARK_INK : "#ffffff";
}

export const textSize = (width: number) => width * 7;

export const brushSize = (width: number) => width * 8;

const luma = ([r, g, b]: Tone) => r * 0.299 + g * 0.587 + b * 0.114;

/** The colour just around a box and the average inside it, far enough apart that the cover shows on a plain page. */
export function tonesOf(
  { data, width, height }: { data: ArrayLike<number>; width: number; height: number },
  box: { x: number; y: number; width: number; height: number },
): [Tone, Tone] {
  const sums = [[0, 0, 0, 0], [0, 0, 0, 0]];
  const [left, top] = [Math.max(0, Math.floor(box.x)), Math.max(0, Math.floor(box.y))];
  const [right, bottom] = [Math.min(width, Math.ceil(box.x + box.width)), Math.min(height, Math.ceil(box.y + box.height))];
  for (let y = Math.max(0, top - 2); y < Math.min(height, bottom + 2); y++) {
    for (let x = Math.max(0, left - 2); x < Math.min(width, right + 2); x++) {
      const sum = sums[x >= left && x < right && y >= top && y < bottom ? 1 : 0];
      const at = (y * width + x) * 4;
      for (let c = 0; c < 3; c++) sum[c] += data[at + c];
      sum[3] += 1;
    }
  }
  const [around, inside] = sums.map((sum) => sum.slice(0, 3).map((each) => Math.round(each / (sum[3] || 1))) as Tone);
  const base = sums[0][3] ? around : inside;
  if (Math.abs(luma(base) - luma(inside)) >= 60) return [base, inside];
  const shift = luma(base) > 127 ? -80 : 80;
  return [base, base.map((each) => Math.min(255, Math.max(0, each + shift))) as Tone];
}

/** One colour per cell, by chance. Nothing of what is covered goes in but the two tones, so unlike a real blur or
 *  mosaic there is no text in it to work back to. */
export function coverCells(
  box: { width: number; height: number },
  [a, b]: [Tone, Tone],
  seed: number,
): { columns: number; rows: number; colors: Tone[] } {
  const size = Math.max(4, Math.min(box.width, box.height) / 4, Math.max(box.width, box.height) / 80);
  const columns = Math.max(1, Math.round(box.width / size));
  const rows = Math.max(1, Math.round(box.height / size));
  let state = seed >>> 0 || 1;
  const chance = () => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) / 2 ** 32;
  };
  const colors = Array.from({ length: columns * rows }, () => {
    const mix = chance();
    return a.map((each, c) => Math.round(each + (b[c] - each) * mix)) as Tone;
  });
  return { columns, rows, colors };
}

/** A canvas nobody sees. An OffscreenCanvas would do too, but the window of an older Mac has none. */
export function spareCanvas(width: number, height: number): CanvasRenderingContext2D | null {
  if (typeof document === "undefined") return null;
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  return canvas.getContext("2d");
}

function drawCover(ctx: Pencil, { color, cover = "solid", tones, seed = 1 }: Mark, from: Point, to: Point): void {
  const box = coveredBox(from, to);
  // First in one solid colour: whatever comes on top, nothing shows through.
  ctx.fillStyle = tones && cover !== "solid" ? `rgb(${tones[0].join(" ")})` : color;
  ctx.fillRect(box.x, box.y, box.width, box.height);
  if (!tones || (cover !== "pixels" && cover !== "blur") || box.width < 1 || box.height < 1) return;
  const { columns, rows, colors } = coverCells(box, tones, seed);
  const small = cover === "blur" ? spareCanvas(columns, rows) : null;
  const edge = (index: number, count: number, start: number, length: number) => start + Math.round((index * length) / count);
  colors.forEach((tone, index) => {
    const [column, row] = [index % columns, Math.floor(index / columns)];
    if (small) {
      small.fillStyle = `rgb(${tone.join(" ")})`;
      small.fillRect(column, row, 1, 1);
      return;
    }
    const [x, y] = [edge(column, columns, box.x, box.width), edge(row, rows, box.y, box.height)];
    ctx.fillStyle = `rgb(${tone.join(" ")})`;
    ctx.fillRect(x, y, edge(column + 1, columns, box.x, box.width) - x, edge(row + 1, rows, box.y, box.height) - y);
  });
  if (small) {
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = "high";
    ctx.drawImage(small.canvas, box.x, box.y, box.width, box.height);
  }
}

type Pencil = Pick<
  CanvasRenderingContext2D,
  | "arc" | "beginPath" | "closePath" | "drawImage" | "ellipse" | "fill" | "fillRect" | "fillText" | "lineTo" | "moveTo"
  | "quadraticCurveTo" | "restore" | "save" | "stroke" | "strokeRect" | "strokeText"
> & {
  fillStyle: unknown;
  strokeStyle: unknown;
  lineWidth: number;
  lineCap: string;
  lineJoin: string;
  font: string;
  textAlign: string;
  textBaseline: string;
  imageSmoothingEnabled: boolean;
  imageSmoothingQuality: string;
};

export function drawMark(ctx: Pencil, mark: Mark): void {
  const { tool, color, points, text = "" } = mark;
  const brush = tool === "redact" && mark.cover === "brush";
  const width = brush ? brushSize(mark.width) : mark.width;
  const [from, to = from] = points;
  if (!from) return;
  ctx.save();
  ctx.strokeStyle = color;
  ctx.fillStyle = color;
  ctx.lineWidth = width;
  ctx.lineCap = "round";
  ctx.lineJoin = "round";
  if (tool === "redact" && !brush) {
    drawCover(ctx, mark, from, to);
  } else if (tool === "rectangle") {
    const box = coveredBox(from, to);
    ctx.strokeRect(box.x, box.y, box.width, box.height);
  } else if (tool === "ellipse") {
    ctx.beginPath();
    ctx.ellipse(
      (from.x + to.x) / 2,
      (from.y + to.y) / 2,
      Math.abs(to.x - from.x) / 2,
      Math.abs(to.y - from.y) / 2,
      0,
      0,
      Math.PI * 2,
    );
    ctx.stroke();
  } else if (tool === "line" || tool === "arrow") {
    ctx.beginPath();
    ctx.moveTo(from.x, from.y);
    ctx.lineTo(to.x, to.y);
    if (tool === "arrow") {
      const angle = Math.atan2(to.y - from.y, to.x - from.x);
      const head = Math.min(width * 5, Math.hypot(to.x - from.x, to.y - from.y) / 2);
      for (const side of [-1, 1]) {
        ctx.moveTo(to.x, to.y);
        const at = angle + Math.PI + (side * Math.PI) / 6;
        ctx.lineTo(to.x + Math.cos(at) * head, to.y + Math.sin(at) * head);
      }
    }
    ctx.stroke();
  } else if (tool === "pen" || brush) {
    ctx.beginPath();
    if (points.length === 1) {
      ctx.arc(from.x, from.y, width / 2, 0, Math.PI * 2);
      ctx.fill();
    } else {
      ctx.moveTo(from.x, from.y);
      // Through the middle of each pair, so a quick hand still draws a smooth line.
      for (let i = 1; i < points.length - 1; i++) {
        const [here, next] = [points[i], points[i + 1]];
        ctx.quadraticCurveTo(here.x, here.y, (here.x + next.x) / 2, (here.y + next.y) / 2);
      }
      const last = points[points.length - 1];
      ctx.lineTo(last.x, last.y);
      ctx.stroke();
    }
  } else if (tool === "number") {
    const radius = width * 5;
    ctx.beginPath();
    ctx.arc(from.x, from.y, radius, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = inkOn(color);
    ctx.font = `600 ${radius * 1.15}px system-ui, sans-serif`;
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.fillText(text, from.x, from.y + radius * 0.06);
  } else {
    const size = textSize(width);
    ctx.font = `600 ${size}px system-ui, sans-serif`;
    ctx.textAlign = "left";
    ctx.textBaseline = "top";
    // An outline keeps it readable on any background.
    ctx.lineWidth = size / 7;
    ctx.strokeStyle = inkOn(color) === DARK_INK ? "#000000" : "#ffffff";
    text.split("\n").forEach((line, index) => {
      const y = from.y + index * size * 1.25;
      ctx.strokeText(line, from.x, y);
      ctx.fillText(line, from.x, y);
    });
  }
  ctx.restore();
}

/** The same kind of file back, or PNG for the kinds a browser can't write. */
export function markedName(name: string, type: string): string {
  const base = name.replace(/\.[^.\\/]*$/, "") || "image";
  return `${base}.${type === "image/jpeg" ? "jpg" : "png"}`;
}

/** Draws the marks into a new picture. What they cover is gone from it, and so is the camera's hidden data
 *  (place, date, device), because only the visible pixels are copied. */
export async function flatten(file: Blob, name: string, marks: readonly Mark[]): Promise<File> {
  const picture = await createImageBitmap(file);
  const canvas = document.createElement("canvas");
  try {
    canvas.width = picture.width;
    canvas.height = picture.height;
    const ctx = canvas.getContext("2d");
    if (!ctx) throw new Error(TOO_LARGE);
    ctx.drawImage(picture, 0, 0);
    for (const mark of marks) drawMark(ctx, mark);
    const type = file.type === "image/jpeg" ? "image/jpeg" : "image/png";
    const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, type, 0.92));
    if (!blob) throw new Error(TOO_LARGE);
    return new File([blob], markedName(name, type), { type });
  } finally {
    picture.close();
    // Frees the pixels now rather than at the next clean-up.
    canvas.width = canvas.height = 0;
  }
}
