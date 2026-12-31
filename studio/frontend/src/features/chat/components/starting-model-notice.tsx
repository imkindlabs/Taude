// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { type ReactElement, useEffect, useRef } from "react";
import { Spinner } from "@/components/ui/spinner";
import { useIsAccountOwner } from "@/features/auth";
import { useT } from "@/i18n";
import { toast } from "@/lib/toast";
import { startServer } from "../api/start-files-api";
import { parseExternalModelId } from "../external-providers";
import { rereadServedWindow } from "../served-window-refresh";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { useExternalProvidersStore } from "../stores/external-providers-store";
import { refreshStartFiles, useStartFile } from "../stores/start-files-store";

/** A big model takes a while to load, so say it's on its way, or why it isn't. */
export function StartingModelNotice(): ReactElement | null {
  const t = useT();
  const owner = useIsAccountOwner();
  const picked = useChatRuntimeStore((s) => parseExternalModelId(s.params.checkpoint)?.providerId ?? null);
  const providerId = owner ? picked : null;
  const file = useStartFile(providerId);
  const state = file?.state;
  const before = useRef(state);
  useEffect(() => {
    // Its context size could not be read while it was down.
    if (before.current === "starting" && state === "running")
      rereadServedWindow(
        useExternalProvidersStore.getState().providers.find((provider) => provider.id === providerId),
      );
    before.current = state;
  }, [state, providerId]);

  if (!providerId || (state !== "starting" && state !== "failed")) return null;
  const retry = () =>
    startServer(providerId)
      .catch((error: unknown) => toast.error(error instanceof Error ? error.message : String(error)))
      .finally(() => void refreshStartFiles());
  return (
    <div
      role="status"
      data-starting-model={state}
      className="mb-2 flex items-center justify-between gap-3 rounded-xl bg-wash-5 px-3.5 py-2 text-ui-13"
    >
      <span className="flex min-w-0 items-center gap-2.5 text-pretty text-muted-foreground">
        {state === "starting" ? <Spinner className="size-3.5 shrink-0" /> : null}
        <span className="min-w-0 whitespace-pre-line break-words">
          {state === "starting"
            ? t("chatComposer.startingModel.starting")
            : (file?.detail ?? t("chatComposer.startingModel.failed"))}
        </span>
      </span>
      {state === "failed" ? (
        <button
          type="button"
          onClick={retry}
          className="shrink-0 cursor-pointer rounded-md bg-foreground px-3 py-1 font-medium text-background transition-opacity hover:opacity-85 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          {t("chatComposer.startingModel.again")}
        </button>
      ) : null}
    </div>
  );
}
