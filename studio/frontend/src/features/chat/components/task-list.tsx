// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { SurfaceHeader } from "@/features/browser/surface-tab";
import { Tooltip, TooltipContent } from "@/components/ui/tooltip";
import { useCopyFeedback } from "@/hooks/use-copy-feedback";
import { useT } from "@/i18n";
import { downloadFile, isDownloadCancelled } from "@/lib/native-files";
import { Tick02Icon } from "@/lib/tick-icon";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";
import { useAuiState } from "@assistant-ui/react";
import {
  CheckListIcon,
  Copy01Icon,
  Download01Icon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { Tooltip as TooltipPrimitive } from "radix-ui";
import { useEffect, useState } from "react";
import { create } from "zustand";
import { useChatActive } from "../runtime-provider";
import {
  type TaskItem,
  latestTaskList,
  stepsInView,
  taskListMarkdown,
  taskProgress,
  updatesTaskList,
} from "../lib/task-list";
import { CHAT_FILE_ICON_BUTTON } from "./chat-file-icon";

const useTaskListStore = create<{
  items: TaskItem[] | null;
  running: boolean;
}>(() => ({ items: null, running: false }));

export function useTaskList(): TaskItem[] | null {
  return useTaskListStore((state) => state.items);
}

export function useTaskListRunning(): boolean {
  return useTaskListStore((state) => state.running);
}

export function TaskListBridge() {
  const running = useAuiState(
    ({ thread }) => thread.isRunning && updatesTaskList(thread.messages.at(-1)),
  );
  const serialized = useAuiState(({ thread }) => {
    const live = thread.isRunning ? thread.messages.at(-1) : undefined;
    return JSON.stringify(latestTaskList(thread.messages, live));
  });
  const shown = useChatActive();
  useEffect(() => {
    useTaskListStore.setState({
      items: shown ? (JSON.parse(serialized) as TaskItem[] | null) : null,
    });
  }, [serialized, shown]);
  useEffect(() => useTaskListStore.setState({ running }), [running]);
  useEffect(() => () => useTaskListStore.setState({ items: null }), []);
  return null;
}

/** A box to tick: dashed while it waits, a light running round it at work, filled once it is done. */
export function StepSign({
  status,
  running,
}: { status: TaskItem["status"]; running: boolean }) {
  const state =
    status === "in_progress" && !running ? "paused" : status;
  return (
    <svg
      viewBox="0 0 16 16"
      aria-hidden="true"
      data-step={state}
      className="step-sign size-4 shrink-0"
    >
      <rect x="1.75" y="1.75" width="12.5" height="12.5" rx="3.5" pathLength="48" />
      {state === "in_progress" ? (
        <rect data-light="" x="1.75" y="1.75" width="12.5" height="12.5" rx="3.5" pathLength="48" />
      ) : null}
      {state === "completed" ? <path pathLength="1" d="m4.9 8.3 2.2 2.2 4.1-4.7" /> : null}
      {state === "paused" ? <path d="M6.4 5.9v4.2M9.6 5.9v4.2" /> : null}
    </svg>
  );
}

export function TaskSteps({
  items,
  running,
  short = false,
}: {
  items: readonly TaskItem[];
  running: boolean;
  /** A long list shows what is near the step at work, and the rest on a click. */
  short?: boolean;
}) {
  const t = useT();
  const [all, setAll] = useState(!short);
  const { from, to } = all ? { from: 0, to: items.length } : stepsInView(items);
  const rest = (count: number) =>
    count > 0 ? (
      <li>
        <button
          type="button"
          onClick={() => setAll(true)}
          className="flex w-full cursor-pointer items-center py-1 ps-[calc(26px*var(--ui-space-scale,1))] text-start text-ui-12 text-muted-foreground transition-colors hover:text-foreground"
        >
          {t("browser.surfaces.planMore", { count })}
        </button>
      </li>
    ) : null;
  return (
    <ol className="flex flex-col">
      {rest(from)}
      {items.slice(from, to).map((item, index) => (
        <li
          key={from + index}
          data-step-row={item.status}
          className={cn(
            "flex min-w-0 items-start gap-2.5 py-1 text-ui-13p5 text-muted-foreground line-through decoration-transparent transition-colors duration-300",
            item.status === "completed" && "decoration-muted-foreground/60",
            item.status === "in_progress" && "font-medium text-foreground",
          )}
        >
          <span className="flex h-5 items-center">
            <StepSign status={item.status} running={running} />
          </span>
          <span dir="auto" className="min-w-0 flex-1 break-words">
            {item.step}
          </span>
        </li>
      ))}
      {rest(items.length - to)}
    </ol>
  );
}

function HeaderAction({
  icon,
  label,
  onClick,
}: {
  icon: IconSvgElement;
  label: string;
  onClick: () => void;
}) {
  return (
    <Tooltip>
      <TooltipPrimitive.Trigger asChild={true}>
        <button
          type="button"
          aria-label={label}
          onClick={onClick}
          className={CHAT_FILE_ICON_BUTTON}
        >
          <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-4" />
        </button>
      </TooltipPrimitive.Trigger>
      <TooltipContent side="bottom" sideOffset={6} className="tooltip-compact">
        {label}
      </TooltipContent>
    </Tooltip>
  );
}

function PlanActions({ items }: { items: readonly TaskItem[] }) {
  const t = useT();
  const { copied, copy } = useCopyFeedback();
  const markdown = () => taskListMarkdown(items, t("browser.surfaces.plan"));
  const save = () =>
    downloadFile(markdown(), "to-dos.md", "text/markdown;charset=utf-8").catch(
      (error) => {
        if (!isDownloadCancelled(error))
          toast.error(t("browser.surfaces.planSaveFailed"));
      },
    );
  return (
    <div
      className="-me-1.5 flex shrink-0 items-center gap-0.5"
      data-plan-actions=""
    >
      <HeaderAction
        icon={copied ? Tick02Icon : Copy01Icon}
        label={
          copied
            ? t("browser.file.copied")
            : t("browser.surfaces.planCopy")
        }
        onClick={() => void copy(markdown())}
      />
      <HeaderAction
        icon={Download01Icon}
        label={t("browser.surfaces.planSave")}
        onClick={() => void save()}
      />
    </div>
  );
}

export function PlanSection({
  items,
  running,
}: { items: readonly TaskItem[]; running: boolean }) {
  const t = useT();
  const progress = taskProgress(items);
  return (
    <section data-activity-plan="" className="group/plan flex flex-col px-3">
      <div className="flex items-center gap-2">
        <h3 className="min-w-0 flex-1 truncate text-ui-12 font-medium text-muted-foreground">
          {t("browser.surfaces.plan")}{" "}
          <span className="ms-1 tabular-nums">
            {t("browser.surfaces.tasksProgress", {
              done: progress.done,
              total: progress.total,
            })}
          </span>
        </h3>
        <div className="opacity-0 transition-opacity group-hover/plan:opacity-100 focus-within:opacity-100 [@media(any-pointer:coarse)]:opacity-100">
          <PlanActions items={items} />
        </div>
      </div>
      <TaskSteps items={items} running={running} />
    </section>
  );
}

export function TaskListPanel() {
  return <TodosView steps={useTaskList()} running={useTaskListRunning()} />;
}

export function TodosView({
  steps: items,
  running = true,
}: { steps: readonly TaskItem[] | null; running?: boolean }) {
  const t = useT();
  if (!items) {
    return (
      <div className="flex size-full items-center justify-center p-6 text-center text-sm text-muted-foreground">
        {t("browser.surfaces.planEmpty")}
      </div>
    );
  }
  const progress = taskProgress(items);
  return (
    <div className="flex size-full min-h-0 flex-col bg-background">
      <SurfaceHeader
        icon={CheckListIcon}
        title={t("browser.surfaces.plan")}
        subtitle={progress.current?.step}
        meta={t("browser.surfaces.tasksProgress", {
          done: progress.done,
          total: progress.total,
        })}
        actions={<PlanActions items={items} />}
      />
      <div className="min-h-0 flex-1 overflow-y-auto px-4 py-3">
        <div
          aria-hidden={true}
          className="mb-2 h-1.5 overflow-hidden rounded-full bg-muted"
        >
          <div
            className="h-full rounded-full bg-switched-on-fill transition-[width] duration-500"
            style={{ width: `${(progress.done / progress.total) * 100}%` }}
          />
        </div>
        <TaskSteps items={items} running={running} />
      </div>
    </div>
  );
}
