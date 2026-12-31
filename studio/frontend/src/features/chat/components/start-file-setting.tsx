// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { type ReactElement, useState } from "react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { useIsAccountOwner } from "@/features/auth";
import { pickNativeStartFile } from "@/features/native-intents";
import { useT } from "@/i18n";
import { isTauriHere } from "@/lib/api-base";
import { toast } from "@/lib/toast";
import {
  chooseStartFile,
  removeStartFile,
  setStartOnOpen,
  startServer,
  stopServer,
} from "../api/start-files-api";
import { refreshStartFiles, useStartFile } from "../stores/start-files-store";

const STATE = {
  stopped: "chatExtras.startFile.stopped",
  starting: "chatExtras.startFile.starting",
  running: "chatExtras.startFile.running",
  failed: "chatExtras.startFile.failed",
} as const;

/** Which script starts the server behind this connection. Saved at once, apart from the form around it. */
export function StartFileSetting({ providerId }: { providerId: string }): ReactElement | null {
  const t = useT();
  const owner = useIsAccountOwner();
  const file = useStartFile(isTauriHere && owner ? providerId : null);
  const [busy, setBusy] = useState(false);
  if (!isTauriHere || !owner) return null;

  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    try {
      await action();
    } catch (error) {
      toast.error(error instanceof Error ? error.message : String(error));
    } finally {
      await refreshStartFiles();
      setBusy(false);
    }
  };
  const choose = () =>
    run(async () => {
      const picked = await pickNativeStartFile();
      if (picked) await chooseStartFile(providerId, picked.token);
    });
  const up = file?.state === "running" || file?.state === "starting";

  return (
    <div data-start-file="" className="flex flex-col gap-3 py-3">
      <div className="flex items-start justify-between gap-4">
        <div className="min-w-0 space-y-1">
          <p className="text-sm font-medium">{t("chatExtras.startFile.title")}</p>
          <p className="text-xs leading-snug text-muted-foreground">
            {t("chatExtras.startFile.about")}
          </p>
          {file ? (
            <p className="truncate font-mono text-xs" title={file.path}>
              {file.path}
            </p>
          ) : null}
        </div>
        <div className="flex shrink-0 gap-2">
          <Button type="button" variant="muted" size="sm" disabled={busy} onClick={() => void choose()}>
            {t(file ? "chatExtras.startFile.change" : "chatExtras.startFile.choose")}
          </Button>
          {file ? (
            <Button
              type="button"
              variant="ghost"
              size="sm"
              disabled={busy}
              onClick={() => void run(() => removeStartFile(providerId))}
            >
              {t("browser.pages.remove")}
            </Button>
          ) : null}
        </div>
      </div>
      {file ? (
        <>
          <div className="flex items-center justify-between gap-4">
            <Label htmlFor="start-file-on-open" className="text-sm">
              {t("chatExtras.startFile.onOpen")}
            </Label>
            <Switch
              id="start-file-on-open"
              checked={file.on_open}
              disabled={busy}
              onCheckedChange={(on) => void run(() => setStartOnOpen(providerId, on))}
            />
          </div>
          <div className="flex items-start justify-between gap-4">
            <p role="status" className="min-w-0 text-sm">
              {t(STATE[file.state])}
              {file.detail ? (
                <span className="block whitespace-pre-line break-words text-xs text-muted-foreground">
                  {file.detail}
                </span>
              ) : null}
            </p>
            <Button
              type="button"
              variant="muted"
              size="sm"
              disabled={busy}
              onClick={() => void run(() => (up ? stopServer(providerId) : startServer(providerId)))}
            >
              {t(up ? "chatExtras.startFile.stop" : "chatExtras.startFile.start")}
            </Button>
          </div>
        </>
      ) : null}
    </div>
  );
}
