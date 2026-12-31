// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect, useMemo, useState } from "react";
import { listGgufVariants } from "@/features/chat/api/chat-api";
import type { GgufVariantDetail } from "@/features/chat/types/api";
import { hfApiToken, useHfTokenStore, useHubModelSearch } from "@/features/hub";
import type { ModelSelectorChangeMeta } from "@/features/model-picker";
import { recommendedQuantForDevice } from "@/features/model-picker/components/model-selector/model-catalog";
import { useInferenceGpuInfo } from "@/hooks/use-gpu-info";
import { classifyGgufFit, ggufVariantFitSizeBytes } from "@/lib/gguf-fit";
import { type ComputerMemory, FIRST_MODELS, firstModels, plainModelName } from "./lib/first-models";

export type FirstModel = {
  id: string;
  name: string;
  bytes: number;
  meta: ModelSelectorChangeMeta;
};

/** Undefined while looking, empty when nothing was found or Hugging Face does not answer. */
export function useFirstModels(): FirstModel[] | undefined {
  const token = hfApiToken(useHfTokenStore((s) => s.token));
  const gpu = useInferenceGpuInfo();
  const { results, isLoading, hasMore, fetchMore, error } = useHubModelSearch("", {
    ownerScope: "unsloth",
    sortBy: "trendingScore",
    keepUnsupportedTags: true,
    hideEmptyUploads: true,
    accessToken: token,
  });
  const [found, setFound] = useState<FirstModel[]>();

  const { available, budgetKnown, memoryTotalGb, deviceCount, systemRamAvailableHostGb, unifiedMemory } = gpu;
  const memory = useMemo<ComputerMemory>(
    () => ({
      gpuGb: available ? memoryTotalGb : 0,
      gpuCount: deviceCount,
      ramGb: systemRamAvailableHostGb,
      shared: unifiedMemory,
    }),
    [available, memoryTotalGb, deviceCount, systemRamAvailableHostGb, unifiedMemory],
  );
  const picked = useMemo(() => (budgetKnown ? firstModels(results, memory) : []), [budgetKnown, results, memory]);
  const pickedIds = picked.map((model) => model.id).join();
  const searching = !error && (!budgetKnown || isLoading || (picked.length < FIRST_MODELS && hasMore));

  useEffect(() => {
    if (budgetKnown && !isLoading && !error && hasMore && picked.length < FIRST_MODELS) fetchMore();
  }, [budgetKnown, isLoading, error, hasMore, picked.length, fetchMore]);

  useEffect(() => {
    if (searching) return;
    const controller = new AbortController();
    const fitOf = (bytes: number) => classifyGgufFit(bytes, memory);
    void Promise.allSettled(
      picked.map(async ({ id, pipelineTag }): Promise<FirstModel> => {
        const listed = await listGgufVariants(id, token, { signal: controller.signal });
        const usual = listed.variants.find((variant) => variant.quant === listed.default_variant) ?? null;
        const variant = recommendedQuantForDevice<GgufVariantDetail>(listed.variants, fitOf, usual, memory.gpuGb);
        if (!variant) throw new Error(`${id} has no file to load`);
        const bytes = ggufVariantFitSizeBytes(variant);
        return {
          id,
          name: plainModelName(id),
          bytes,
          meta: {
            source: "hub",
            isLora: false,
            ggufVariant: variant.quant,
            ggufFilename: variant.filename,
            isDownloaded: variant.downloaded === true,
            expectedBytes: bytes,
            isGguf: true,
            isVision: listed.has_vision,
            pipelineTag,
          },
        };
      }),
    ).then((answers) => {
      if (controller.signal.aborted) return;
      setFound(answers.flatMap((answer) => (answer.status === "fulfilled" ? [answer.value] : [])));
    });
    return () => controller.abort();
    // The ids say when other models were picked; the list itself is new on every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [searching, pickedIds, token]);

  return found;
}
