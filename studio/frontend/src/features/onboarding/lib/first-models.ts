// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { classifyGgufFit, type GgufFitClass, requiredGgufMemoryGb } from "../../../lib/gguf-fit.ts";

/** What a listing on Hugging Face says about a model. */
export type ListedModel = {
  id: string;
  isGguf: boolean;
  pipelineTag?: string;
  totalParams?: number;
};

export type ComputerMemory = {
  /** 0 without a graphics card. */
  gpuGb: number;
  gpuCount: number;
  ramGb: number;
  /** The graphics card and the system share one memory, as on a Mac. */
  shared: boolean;
};

export const FIRST_MODELS = 3;

/** Models that talk; the same list holds ones for pictures, video, speech and search. */
const TALKS: ReadonlySet<string> = new Set(["text-generation", "image-text-to-text", "any-to-any"]);
/** The usual size of a file at four bits, with its extra tables. */
const BYTES_PER_PARAM = 0.6;
/** Without a graphics card a bigger one answers slower than people read. */
const CPU_MAX_PARAMS = 5e9;
/** Shared memory also has to hold the system and what else is open. */
const SHARED_PART = 0.6;
const RAM_PART = 0.5;

export function runsWell(params: number, memory: ComputerMemory): boolean {
  const bytes = params * BYTES_PER_PARAM;
  if (memory.gpuGb <= 0) {
    return params <= CPU_MAX_PARAMS && requiredGgufMemoryGb(bytes) <= memory.ramGb * RAM_PART;
  }
  const gpuGb = memory.shared ? memory.gpuGb * SHARED_PART : memory.gpuGb;
  return classifyGgufFit(bytes, { gpuGb, gpuCount: memory.gpuCount }) === "fits";
}

/** How a file of this size runs here. Without a graphics card the RAM has to hold it. */
export function fileFit(bytes: number, { gpuGb, gpuCount, ramGb }: ComputerMemory): GgufFitClass {
  return classifyGgufFit(bytes, gpuGb > 0 ? { gpuGb, gpuCount } : { gpuGb, systemRamGb: ramGb });
}

const EDITION = /[-_](?:gguf|it|instruct|qat|mtp|thinking|\d{4})(?=[-_]|$)/gi;

/** "unsloth/gemma-4-12b-it-qat-GGUF" and "unsloth/gemma-4-12B-it-GGUF" are one model to a newcomer. */
export function modelFamily(id: string): string {
  return (id.split("/").pop() ?? id).replace(EDITION, "").toLowerCase();
}

/** The name without the parts only experts read: "Qwen3.5 9B". */
export function plainModelName(id: string): string {
  return (id.split("/").pop() ?? id).replace(EDITION, "").replace(/[-_]+/g, " ").trim();
}

/** The most popular models that run well here, the strongest first. `popular` comes sorted by popularity. */
export function firstModels<T extends ListedModel>(popular: readonly T[], memory: ComputerMemory): T[] {
  const families = new Set<string>();
  const picked: T[] = [];
  for (const model of popular) {
    if (picked.length === FIRST_MODELS) break;
    if (!model.isGguf || !model.totalParams || !TALKS.has(model.pipelineTag ?? "")) continue;
    const family = modelFamily(model.id);
    if (families.has(family) || !runsWell(model.totalParams, memory)) continue;
    families.add(family);
    picked.push(model);
  }
  return picked.sort((a, b) => (b.totalParams ?? 0) - (a.totalParams ?? 0));
}
