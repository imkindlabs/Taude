// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { useChatArtifactsStore } from "@/features/chat/artifacts/store";
import { useT } from "@/i18n";
import { isLive, type Pull } from "./pull-requests";

/** What the model is asked to do about it. The person reads it in the message box before it is sent. */
export function pullFixPrompt(pull: Pull): string | null {
  if (!isLive(pull)) return null;
  const name = `pull request #${pull.number} in ${pull.repository}`;
  const base = pull.base ?? "the main branch";
  if (pull.conflicts) {
    return `Fix the merge conflicts of ${name}. Bring ${base} into this branch, keep what both sides meant, run the tests, then commit and push.`;
  }
  if (pull.checks === "failed") {
    return `The checks of ${name} failed. Look at why, fix the cause, run the same checks here, then commit and push.`;
  }
  return null;
}

/** Puts that into the message box; nothing where there is nothing to fix. */
export function PullFix({ pull, onUse, className }: { pull: Pull; onUse?: () => void; className?: string }): ReactNode {
  const t = useT();
  const prompt = pullFixPrompt(pull);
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
