// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { WorkflowId } from "../workflows";

/** English on purpose: it is what the image models were trained on, whatever language the page is in. */
export const IMAGE_STYLES = {
  photo: "natural light photograph, sharp focus, realistic detail",
  film: "35mm film photograph, soft grain, muted colors, cinematic light",
  studio: "studio product photograph, softbox lighting, plain background",
  anime: "anime illustration, clean lines, cel shading, vivid colors",
  comic: "comic book illustration, bold ink outlines, halftone dots, bright flat colors",
  watercolor: "watercolor painting, soft washes, visible paper texture",
  oil: "oil painting, thick brush strokes, rich colors",
  sketch: "pencil sketch, fine hatching on white paper",
  render: "stylized 3D cartoon render, rounded shapes, smooth matte materials, soft light",
  clay: "claymation scene, handmade clay figures, soft light",
  pixel: "pixel art, 16-bit game graphics, large square pixels, limited palette",
  poster: "mid-century screen print illustration, flat simple shapes, limited color palette",
} as const;

export type ImageStyleId = keyof typeof IMAGE_STYLES;

export const STYLE_IDS = Object.keys(IMAGE_STYLES) as ImageStyleId[];

/** The others keep the look of the image they work on. */
const STYLED_WORKFLOWS: readonly WorkflowId[] = ["create", "edit", "transform", "reference"];

export function takesStyle(workflow: WorkflowId): boolean {
  return STYLED_WORKFLOWS.includes(workflow);
}

export function withStyle(prompt: string, style: ImageStyleId | null): string {
  const text = prompt.trim();
  // A JSON caption is a document, so words after it would break it.
  if (!style || !text || text.startsWith("{") || splitStyle(text).style === style) return text;
  return `${text.replace(/[.,;\s]+$/, "")}, ${IMAGE_STYLES[style]}`;
}

/** The user's own words and the style that was added to them. */
export function splitStyle(prompt: string): { text: string; style: ImageStyleId | null } {
  const text = prompt.trim();
  for (const style of STYLE_IDS) {
    const end = `, ${IMAGE_STYLES[style]}`;
    if (text.endsWith(end) && text.length > end.length) return { text: text.slice(0, -end.length), style };
  }
  return { text, style: null };
}
