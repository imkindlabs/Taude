// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import type { ReactElement } from "react";
import { useFolderLock } from "@/features/auth/folder-lock";
import { useT } from "@/i18n";
import { useSandboxCapability } from "../permission-mode-select";
import { osSandboxMissing } from "../sandbox-level";
import { useSandboxSetupDialogStore } from "../sandbox-setup-dialog";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";

/** Code can only run commands inside the sandbox, so say so before the model runs into it. */
export function SandboxNeededNotice(): ReactElement | null {
  const t = useT();
  const code = useChatRuntimeStore((s) => s.codeWorkspace);
  const locked = useFolderLock();
  const missing = osSandboxMissing(useSandboxCapability(code && locked));
  if (!missing) return null;
  return (
    <div
      role="status"
      data-sandbox-needed=""
      className="mb-2 flex items-center justify-between gap-3 rounded-xl bg-wash-5 px-3.5 py-2 text-ui-13"
    >
      <span className="min-w-0 text-pretty text-muted-foreground">
        {t("chatComposer.sandboxNeeded.text")}
      </span>
      <button
        type="button"
        onClick={() => useSandboxSetupDialogStore.getState().setOpen(true)}
        className="shrink-0 cursor-pointer rounded-md bg-foreground px-3 py-1 font-medium text-background transition-opacity hover:opacity-85 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
      >
        {t("chatComposer.sandboxNeeded.setUp")}
      </button>
    </div>
  );
}
