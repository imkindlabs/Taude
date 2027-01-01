// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

export const TASK_LIST_TOOL = "update_todos";

export function taskListTools(multiStep: boolean): string[] {
  return multiStep ? [TASK_LIST_TOOL] : [];
}

export type TaskStatus = "pending" | "in_progress" | "completed";

export type TaskItem = { step: string; status: TaskStatus };

const STATUSES = new Set<TaskStatus>(["pending", "in_progress", "completed"]);

type PartLike = {
  type?: string;
  toolName?: string;
  args?: unknown;
  result?: unknown;
};
type MessageLike = { content: readonly unknown[]; status?: { type?: string } };

/** `writing`: the call is still coming in, so its last step counts only once it has its status. */
export function parseTaskList(args: unknown, writing = false): TaskItem[] | null {
  const todos = (args as { todos?: unknown } | null)?.todos;
  if (!Array.isArray(todos)) return null;
  const items: TaskItem[] = [];
  for (const [at, todo] of todos.entries()) {
    const { step, status } = (typeof todo === "string" ? { step: todo } : (todo ?? {})) as {
      step?: unknown;
      status?: unknown;
    };
    if (typeof step !== "string" || !step.trim()) continue;
    if (status === undefined ? writing && at === todos.length - 1 : !STATUSES.has(status as TaskStatus)) continue;
    items.push({ step: step.trim(), status: (status as TaskStatus | undefined) ?? "pending" });
  }
  const first = items.find((item) => item.status === "pending");
  if (first && !items.some((item) => item.status === "in_progress")) first.status = "in_progress";
  return items.length > 0 ? items : null;
}

function textOf(result: unknown): string {
  const text = (result as { text?: unknown } | null)?.text ?? result;
  return typeof text === "string" ? text : "";
}

function rejected(result: unknown): boolean {
  return textOf(result).startsWith("Error:");
}

const MARKS: Record<string, TaskStatus> = { " ": "pending", ">": "in_progress", x: "completed" };

/** Every result says how the whole list stands (task_list.py), because a step onwards is only "next". */
function toldTaskList(result: unknown): TaskItem[] | null {
  const lines = [...textOf(result).matchAll(/^\d+\. \[([ >x])\] (.+)$/gm)];
  return lines.length > 0 ? lines.map(([, mark, step]) => ({ step, status: MARKS[mark] })) : null;
}

/** The step at work at the end of a whole answer was the last one: the model is not asked to tick it. */
function endedList(items: TaskItem[], message: MessageLike): TaskItem[] {
  const open = items.filter((item) => item.status !== "completed");
  const parts = message.content as readonly (PartLike & { text?: unknown })[];
  const last = parts.filter((part) => part?.type !== "source").at(-1);
  const answered = last?.type === "text" && typeof last.text === "string" && last.text.trim() !== "";
  return message.status?.type === "complete" && answered && open.length === 1 && open[0].status === "in_progress"
    ? items.map((item) => ({ ...item, status: "completed" }))
    : items;
}

const settledLists = new WeakMap<object, TaskItem[] | null>();

/** The list a message ends with. One that is still being written counts once it is as long as the last. */
export function messageTaskList(message: MessageLike): TaskItem[] | null {
  let written: TaskItem[] | null = null;
  for (let index = message.content.length - 1; index >= 0; index--) {
    const part = message.content[index] as PartLike;
    if (
      part?.type !== "tool-call" ||
      part.toolName !== TASK_LIST_TOOL ||
      rejected(part.result)
    )
      continue;
    const items = toldTaskList(part.result) ?? parseTaskList(part.args, part.result === undefined);
    if (!items) continue;
    if (part.result !== undefined) return endedList(written && written.length >= items.length ? written : items, message);
    written ??= items;
  }
  return written;
}

/** What the model said it is about to do, above its list. */
export function messageGoal(message: MessageLike): string | null {
  for (let index = message.content.length - 1; index >= 0; index--) {
    const part = message.content[index] as PartLike;
    if (part?.type !== "tool-call" || part.toolName !== TASK_LIST_TOOL || rejected(part.result)) continue;
    const goal = (part.args as { goal?: unknown } | null)?.goal;
    if (typeof goal === "string" && goal.trim()) return goal.trim();
  }
  return null;
}

const SHORT = 12;

/** A long list in a chat: the last finished step, the one at work and what comes next. */
export function stepsInView(items: readonly TaskItem[]): { from: number; to: number } {
  if (items.length <= SHORT) return { from: 0, to: items.length };
  const at = items.findIndex((item) => item.status !== "completed");
  const from = Math.min(Math.max(0, (at < 0 ? items.length : at) - 1), items.length - SHORT + 2);
  const to = from + SHORT - 2;
  // A line that says "one more" takes the room of the one.
  return { from: from === 1 ? 0 : from, to: to === items.length - 1 ? items.length : to };
}

export function updatesTaskList(message: MessageLike | undefined): boolean {
  return message !== undefined && messageTaskList(message) !== null;
}

export function latestTaskList(
  messages: readonly MessageLike[],
  live?: MessageLike,
): TaskItem[] | null {
  for (let index = messages.length - 1; index >= 0; index--) {
    const message = messages[index];
    let items: TaskItem[] | null | undefined;
    if (message === live) items = messageTaskList(message);
    else {
      items = settledLists.get(message);
      if (items === undefined) {
        items = messageTaskList(message);
        settledLists.set(message, items);
      }
    }
    if (items) return items;
  }
  return null;
}

export function taskProgress(items: readonly TaskItem[]) {
  const done = items.filter((item) => item.status === "completed").length;
  const current = items.find((item) => item.status === "in_progress") ?? null;
  return {
    done,
    total: items.length,
    current,
    finished: done === items.length,
  };
}

export function taskListMarkdown(items: readonly TaskItem[], title: string): string {
  const lines = items.map((item) => {
    const mark = item.status === "completed" ? "x" : " ";
    const step = item.step.replace(/\s*\n\s*/g, " ");
    return `- [${mark}] ${step}`;
  });
  return `# ${title}\n\n${lines.join("\n")}\n`;
}
