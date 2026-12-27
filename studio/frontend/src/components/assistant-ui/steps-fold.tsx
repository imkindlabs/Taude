// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useAuiState } from "@assistant-ui/react";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactNode, useState } from "react";
import { useChatPreferencesStore } from "@/features/chat/stores/chat-preferences-store";
import { viewLevelOf } from "@/features/chat/utils/display-visibility";
import { useT } from "@/i18n";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { cn } from "@/lib/utils";
import { type StepsBeforeAnswer, stepsBeforeAnswer } from "./steps-before-answer";

/** In the Focus view a finished answer has its work behind one line; index.css hides it by `attribute`. */
export function useStepsFold(): { attribute: "folded" | undefined; line: ReactNode } {
  const focus = useChatPreferencesStore((state) => viewLevelOf(state) === "focus");
  // Three numbers in one text, so a new message object with the same steps is no render.
  const found = useAuiState(({ message }) => {
    const status = message.status?.type;
    if (!focus || status === "running" || status === "requires-action") return "";
    const found = stepsBeforeAnswer(message);
    return found ? `${found.steps} ${found.failed} ${found.answerAt}` : "";
  });
  const [open, setOpen] = useState(false);
  if (!found) return { attribute: undefined, line: null };
  const [steps, failed, answerAt] = found.split(" ").map(Number);
  return {
    attribute: open ? undefined : "folded",
    line: <StepsLine steps={steps} failed={failed} answerAt={answerAt} open={open} onToggle={() => setOpen(!open)} />,
  };
}

function StepsLine({
  steps,
  failed,
  answerAt,
  open,
  onToggle,
}: StepsBeforeAnswer & { open: boolean; onToggle: () => void }) {
  const t = useT();
  return (
    <button
      type="button"
      data-steps-line=""
      // As a folded group of tool calls has them: jumping to a hidden step ends here (chat-output-target.ts).
      data-chat-part-start={0}
      data-chat-part-end={answerAt - 1}
      aria-expanded={open}
      onClick={onToggle}
      className="mb-3 flex min-h-5 cursor-pointer items-center gap-2 rounded-sm text-sm text-trace-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      {t(steps === 1 ? "settings.chat.view.step" : "settings.chat.view.steps", { count: steps })}
      {/* Folded work must not hide what went wrong. */}
      {failed > 0 && <span className="text-destructive">· {t("browser.surfaces.activityFailed", { count: failed })}</span>}
      <HugeiconsIcon
        icon={ChevronDownStandardIcon}
        strokeWidth={1.75}
        className={cn("size-3.5 transition-transform motion-reduce:transition-none", !open && "-rotate-90 rtl:rotate-90")}
      />
    </button>
  );
}
