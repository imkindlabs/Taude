// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import type { ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { useChatArtifactsStore } from "@/features/chat/artifacts/store";
import { useT } from "@/i18n";
import { isLive, type Pull } from "./pull-requests";

/** What the model is asked to do about it. The person reads it in the message box before it is sent. */
export function pullFixPrompt(pull: Pull, t: ReturnType<typeof useT>): string | null {
  if (!isLive(pull)) return null;
  const { number, repository, base = "main" } = pull;
  if (pull.conflicts) return t("github.pull.fixConflicts", { number, repository, base });
  return pull.checks === "failed" ? t("github.pull.fixChecks", { number, repository }) : null;
}

/** Puts that into the message box; nothing where there is nothing to fix. */
export function PullFix({ pull, onUse, className }: { pull: Pull; onUse?: () => void; className?: string }): ReactNode {
  const t = useT();
  const prompt = pullFixPrompt(pull, t);
  if (!prompt) return null;
  return (
    <Button
      type="button"
      variant="secondary"
      size="xs"
      data-pull-fix=""
      className={className}
      onClick={() => {
        onUse?.();
        useChatArtifactsStore.getState().stageFixPrompt(prompt);
      }}
    >
      {t("shell.pull.fix")}
    </Button>
  );
}
