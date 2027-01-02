// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { LiveGenerationLine } from "@/components/assistant-ui/live-generation-line";
import { useMessageMemo } from "@/components/assistant-ui/use-message-memo";
import { WorkSign } from "@/components/assistant-ui/work-sign";
import {
  formatPrefillDetails,
  formatPrefillTimeLeft,
  prefillPercent,
  replyActivity,
  useChatPreferencesStore,
  useChatRuntimeStore,
} from "@/features/chat";
import { ApprovalMark } from "@/features/chat/components/approval-mark";
import { StepSign, TaskSteps } from "@/features/chat/components/task-list";
import { type TaskItem, messageGoal, messageTaskList, taskProgress } from "@/features/chat/lib/task-list";
import { useModelWait } from "@/features/chat/stores/model-wait";
import { presentedProgress, useDownloadManagerStore } from "@/features/hub/download-manager";
import { useLocale, useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { lasted } from "@/lib/lasted";
import { cn } from "@/lib/utils";
import { visibleInterval } from "@/lib/visible-interval";
import { useAuiState } from "@assistant-ui/react";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FC, type ReactNode, useEffect, useId, useState } from "react";
import { create } from "zustand";
import { waitsForPerson } from "./tool-fold-exemptions";

/** How long each word stays, in seconds. */
const STAY = 5;

/** The seconds since `from`, counted while the window can be seen. */
function useSecondsSince(from: number): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => visibleInterval(() => setNow(Date.now()), 1000), []);
  return Math.max(0, Math.floor((now - from) / 1000));
}

/** While there is nothing more exact to say: one word after another. */
const WorkingWords: FC = () => {
  const t = useT();
  const [mounted] = useState(() => ({ at: Date.now(), offset: Math.floor(Math.random() * 1000) }));
  const words = t("generationStats.words").split("|");
  const turn = Math.floor(useSecondsSince(mounted.at) / STAY) + mounted.offset;
  return (
    <Label slot="working-words" said={t("generationStats.working")} key={turn}>
      {words[turn % words.length]}
    </Label>
  );
};

const Label: FC<{ slot: string; said?: string; children: ReactNode }> = ({ slot, said, children }) => (
  <span data-slot={slot} className="min-w-0">
    {said ? <span className="sr-only">{said}</span> : null}
    <span
      dir="auto"
      aria-hidden={said ? true : undefined}
      className="generating-glint max-w-full text-ellipsis animate-in fade-in-0 slide-in-from-bottom-1 duration-300"
    >
      {children}
    </span>
  </span>
);

const HowLong: FC = () => {
  const t = useT();
  const [mounted] = useState(() => Date.now());
  // The answer's own beginning, so the time goes on between its steps.
  const seconds = useSecondsSince(useAuiState(({ message }) => message.createdAt?.getTime()) ?? mounted);
  return seconds >= 1 ? (
    <span className="shrink-0 text-ui-12 tabular-nums opacity-70">
      {lasted(seconds, t)}
    </span>
  ) : null;
};

/** What the model does, as exactly as it is known: the engine's own state, the step of its list, or a word. */
const GeneratingStatus: FC<{ step: string | null; waits: boolean }> = ({ step, waits }) => {
  // Keyed like DiffusionCanvas: a first turn reads "__default" until the thread persists.
  const threadKey =
    useAuiState(({ threadListItem }) => threadListItem.remoteId) ?? "__default";
  const prefill = useChatRuntimeStore(
    (s) => s.liveGenerationByThreadId[threadKey]?.prefill ?? null,
  );
  const labelShown = useChatRuntimeStore(
    (s) => s.liveGenerationByThreadId[threadKey]?.prefillShown === true,
  );
  // A reply can decode with nothing to show yet (a tool call being written): past the prompt, back to Working.
  const decoding = useChatRuntimeStore(
    (s) => s.liveGenerationByThreadId[threadKey]?.decode != null,
  );
  const compacting = useChatRuntimeStore(
    (s) => s.liveGenerationByThreadId[threadKey]?.compacting === true,
  );
  const starting = useChatRuntimeStore(
    (s) => s.liveGenerationByThreadId[threadKey]?.starting === true,
  );
  const wait = useModelWait(({ wait }) => (wait && (wait.threadId ?? threadKey) === threadKey ? wait : null));
  const download = useDownloadManagerStore((s) => (wait?.jobKey ? s.jobs[wait.jobKey] : undefined));
  const showDetails = useChatPreferencesStore((s) => s.showGenerationDetails);
  const locale = useLocale();
  const t = useT();
  if (wait) {
    return (
      <Label slot="model-wait">
        {download
          ? t("generationStats.downloadingModel", {
              model: wait.model,
              percent: Math.floor(presentedProgress(download).fraction * 100),
            })
          : t("generationStats.loadingModel", { model: wait.model })}
      </Label>
    );
  }
  if (compacting) {
    return <Label slot="compacting-progress">{t("generationStats.compactingContext")}</Label>;
  }
  if (starting && prefill === null && !decoding) {
    return <Label slot="starting-claude">{t("generationStats.startingClaude")}</Label>;
  }
  const percent = prefill ? prefillPercent(prefill) : null;
  // Held at 100% until the first token: going back to Working... for that moment would flash too.
  // A connected server never says that it writes now, so what it wrote says it.
  if (prefill === null || !labelShown || percent === null || decoding || !waits) {
    return step ? <Label slot="working-step" key={step}>{step}</Label> : <WorkingWords />;
  }
  const timeLeft = formatPrefillTimeLeft(prefill, t);
  return (
    <span
      data-slot="prefill-progress"
      className="generating-glint min-w-0 tabular-nums whitespace-normal!"
    >
      {t("generationStats.processingPrompt", { percent })}
      {timeLeft ? ` · ${timeLeft}` : null}
      {showDetails ? ` · ${formatPrefillDetails(prefill, t, locale)}` : null}
    </span>
  );
};

/** A list folded while the model works stays folded for the next one. */
const useFolded = create<{ folded: boolean }>(() => ({ folded: false }));

const sameSteps = (a: TaskItem[] | null, b: TaskItem[] | null): boolean =>
  a === b ||
  (a !== null && b !== null && a.length === b.length &&
    a.every((item, at) => item.step === b[at]?.step && item.status === b[at]?.status));

/** Under an answer: its list, and what is being done from the moment it was asked until the end. */
export const AnswerProgress: FC = () => {
  const running = useAuiState(({ message }) => message.status?.type === "running");
  const steps = useMessageMemo((message) => messageTaskList(message), [], sameSteps);
  if (running) return <Working steps={steps} />;
  return steps ? <Finished steps={steps} /> : null;
};

const Working: FC<{ steps: TaskItem[] | null }> = ({ steps }) => {
  const t = useT();
  const doing = useMessageMemo((message) => replyActivity(message.content), []);
  const confirmations = useChatRuntimeStore((s) => s.toolConfirmations);
  const first = useAuiState(({ message }) => message.content.length === 0);
  const waits = useMessageMemo(
    (message) => message.parts.some((part) => waitsForPerson(part, confirmations)),
    [confirmations],
  );
  const folded = useFolded((s) => s.folded);
  return (
    <div data-slot="answer-progress" className={cn("flex min-w-0 flex-col gap-3", !first && "mt-4")}>
      {steps ? (
        <TodoCard
          steps={steps}
          running={!waits}
          open={!folded}
          onToggle={() => useFolded.setState({ folded: !folded })}
        />
      ) : null}
      <div className="flex min-h-6 w-full min-w-0 items-center gap-2.5 text-start text-sm text-muted-foreground">
        <span className="flex size-4 shrink-0 items-center justify-center">
          {waits ? <ApprovalMark className="size-3.5" /> : <WorkSign doing={doing} />}
        </span>
        {waits ? (
          <span className="min-w-0 truncate">{t("shell.navigation.chatAwaitingApproval")}</span>
        ) : (
          <GeneratingStatus
            // The open list already has the step in bright letters.
            step={steps && folded ? (taskProgress(steps).current?.step ?? null) : null}
            waits={doing === "wait"}
          />
        )}
        <HowLong />
        <LiveGenerationLine />
      </div>
    </div>
  );
};

const Finished: FC<{ steps: TaskItem[] }> = ({ steps }) => {
  const { finished } = taskProgress(steps);
  // What was left undone is worth seeing; a list that is done has nothing more to say.
  const [open, setOpen] = useState(!finished);
  return (
    <div data-slot="answer-progress" className="mt-4 flex min-w-0 flex-col">
      {open ? (
        <TodoCard steps={steps} running={false} open={true} onToggle={() => setOpen(false)} />
      ) : (
        <button
          type="button"
          aria-expanded={false}
          onClick={() => setOpen(true)}
          className="flex min-h-6 w-fit cursor-pointer items-center gap-2.5 rounded-md text-start text-sm text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          <StepSign status={finished ? "completed" : "in_progress"} running={false} />
          <HowFar steps={steps} open={false} />
        </button>
      )}
    </div>
  );
};

const HowFar: FC<{ steps: TaskItem[]; open: boolean }> = ({ steps, open }) => {
  const t = useT();
  const { done, total } = taskProgress(steps);
  return (
    <span className="flex shrink-0 items-center gap-1 text-ui-12 leading-5 text-muted-foreground tabular-nums">
      {t("browser.surfaces.tasksProgress", { done, total })}
      <HugeiconsIcon
        icon={ChevronDownStandardIcon}
        className={cn("size-3.5 transition-transform duration-200", !open && "-rotate-90 rtl:rotate-90")}
      />
    </span>
  );
};

/** The plan of an answer: what the model set out to do in its own words, then the steps as they get done. */
const TodoCard: FC<{
  steps: TaskItem[];
  running: boolean;
  open: boolean;
  onToggle: () => void;
}> = ({ steps, running, open, onToggle }) => {
  const t = useT();
  const list = useId();
  const goal = useMessageMemo((message) => messageGoal(message), []);
  return (
    <div
      data-slot="answer-steps"
      className="min-w-0 rounded-xl border border-border/70 px-4 py-3 animate-in fade-in-0 duration-200"
    >
      <button
        type="button"
        aria-expanded={open}
        aria-controls={list}
        onClick={onToggle}
        className="flex w-full min-w-0 cursor-pointer items-start gap-4 rounded-md text-start focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
      >
        <span
          dir="auto"
          className={cn("min-w-0 flex-1 text-ui-14 leading-5 break-words", goal ? "text-foreground" : "text-muted-foreground", !open && "truncate")}
        >
          {goal ?? t("browser.surfaces.plan")}
        </span>
        <HowFar steps={steps} open={open} />
      </button>
      {open ? (
        <div id={list} className="mt-2.5">
          <TaskSteps items={steps} running={running} short={true} />
        </div>
      ) : null}
    </div>
  );
};
