// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export interface RunImage {
  id: string;
  prompt: string;
  model?: string | null;
  workflow?: string | null;
  created_at: number;
}

export interface ImageRun<T> {
  key: string;
  images: T[];
  /** The next image is being made for this request. */
  running: boolean;
}

// Pressing "again" within this time adds to the same request, in seconds.
const SAME_REQUEST = 600;

/** Neighbours made from the same words with the same model are one request, as the user sees it. */
export function groupRuns<T extends RunImage>(
  images: readonly T[],
  runningPrompt: string | null = null,
  now: number = Date.now() / 1000,
): ImageRun<T>[] {
  const runs: ImageRun<T>[] = [];
  for (const image of images) {
    const last = runs.at(-1)?.images.at(-1);
    if (
      last &&
      last.prompt === image.prompt &&
      (last.model ?? null) === (image.model ?? null) &&
      (last.workflow ?? null) === (image.workflow ?? null) &&
      Math.abs(last.created_at - image.created_at) <= SAME_REQUEST
    ) {
      runs[runs.length - 1].images.push(image);
    } else {
      runs.push({ key: image.id, images: [image], running: false });
    }
  }
  // A run grows at its front, so its oldest image is the one that stays.
  for (const run of runs) run.key = run.images[run.images.length - 1].id;
  if (runningPrompt !== null) {
    const newest = runs[0]?.images[0];
    if (newest && newest.prompt === runningPrompt && now - newest.created_at <= SAME_REQUEST) runs[0].running = true;
    else runs.unshift({ key: "running", images: [], running: true });
  }
  return runs;
}

/** "unsloth/FLUX.2-klein-4B-GGUF" is "FLUX.2-klein-4B" to everyone who reads it. */
export function shortModelName(model: string | null | undefined): string {
  const name = (model ?? "").split(/[\\/]/).at(-1) ?? "";
  return name.replace(/\.(gguf|safetensors)$/i, "").replace(/-GGUF$/i, "");
}
