// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactNode, useMemo, useState } from "react";
import { LineCounts } from "@/components/line-counts";
// eslint-disable-next-line no-restricted-imports -- not exported by the feature barrel
import { type ActivityTranslate, describeRun } from "@/features/chat/lib/activity";
import { useChatPreferencesStore } from "@/features/chat/stores/chat-preferences-store";
import { viewLevelOf } from "@/features/chat/utils/display-visibility";
import { type TranslationKey, useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { cn } from "@/lib/utils";
import { type StepsBeforeAnswer, stepsBeforeAnswer } from "./steps-before-answer";
import { useMessageMemo } from "./use-message-memo";

/** A new message object with the same steps is no render. */
const sameSteps = (a: StepsBeforeAnswer | null, b: StepsBeforeAnswer | null): boolean =>
  a === b ||
  (a !== null &&
    b !== null &&
    a.answerAt === b.answerAt &&
    a.steps.length === b.steps.length &&
    a.steps.every((step, at) => step === b.steps[at]));

/** In the Focus view a finished answer has its work behind one line; index.css hides it by `attribute`. */
export function useStepsFold(): { attribute: "folded" | undefined; line: ReactNode } {
  const focus = useChatPreferencesStore((state) => viewLevelOf(state) === "focus");
  const found = useMessageMemo(
    (message) => {
      const status = message.status?.type;
      return !focus || status === "running" || status === "requires-action" ? null : stepsBeforeAnswer(message);
    },
    [focus],
    sameSteps,
  );
  const [open, setOpen] = useState(false);
  if (!found) return { attribute: undefined, line: null };
  return {
    attribute: open ? undefined : "folded",
    line: <StepsLine {...found} open={open} onToggle={() => setOpen(!open)} />,
  };
}

function StepsLine({
  steps,
  answerAt,
  open,
  onToggle,
}: StepsBeforeAnswer & { open: boolean; onToggle: () => void }) {
  const t = useT();
  const { text, failed, delta } = useMemo(() => {
    const say: ActivityTranslate = (key, values) => t(`chatExtras.activity.${key}` as TranslationKey, values);
    return describeRun(steps, say);
  }, [steps, t]);
  return (
    <button
      type="button"
      data-steps-line=""
      // As a folded group of tool calls has them: jumping to a hidden step ends here (chat-output-target.ts).
      data-chat-part-start={0}
      data-chat-part-end={answerAt - 1}
      aria-expanded={open}
      title={t(steps.length === 1 ? "settings.chat.view.step" : "settings.chat.view.steps", { count: steps.length })}
      onClick={onToggle}
      className="mb-3 flex min-h-5 max-w-full cursor-pointer items-center gap-2 rounded-sm text-sm text-trace-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      <span className="min-w-0 truncate">{text}</span>
      {/* Folded work must not hide what went wrong. */}
      {failed > 0 && (
        <span className="shrink-0 text-destructive">{t("browser.surfaces.activityFailed", { count: failed })}</span>
      )}
      <LineCounts added={delta[0]} removed={delta[1]} />
      <HugeiconsIcon
        icon={ChevronDownStandardIcon}
        strokeWidth={1.75}
        className={cn("size-3.5 shrink-0 transition-transform motion-reduce:transition-none", !open && "-rotate-90 rtl:rotate-90")}
      />
    </button>
  );
}
