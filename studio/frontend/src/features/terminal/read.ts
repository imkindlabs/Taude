// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch, isAccountOwner } from "@/features/auth";
import { listChatProjects } from "@/features/chat/api/chat-api";
import { READ_TERMINAL_TOOL, linesAsked } from "@/features/chat/lib/terminal-tool";
import { chatKeyOfThread } from "@/features/browser/store";
import { isTauriHere } from "@/lib/api-base";
import { lastLines } from "./last-lines";
import { shells } from "./open-shells";
import type { Shell } from "./shells";

/** Another window may have the chat's terminal, so one without it lets that one answer first. */
const OTHERS_FIRST_MS = 1500;
const POST_TIMEOUT_MS = 5000;

/** Always there while a chat may run commands: a list of tools that changes makes a model read the whole chat anew. */
export function terminalTool(commandsOn: boolean): string[] {
  return commandsOn && isTauriHere && isAccountOwner() ? [READ_TERMINAL_TOOL] : [];
}

/** The chat's own terminal, else one that stands in the folder the chat works in. */
async function shellFor(chat: string, projectId: string | null): Promise<Shell | undefined> {
  const open = [...shells.values()];
  const own = open.filter(({ chats }) => chats.has(chat) || chats.has(chatKeyOfThread(chat)));
  if (own.length || !open.length || !projectId) return own.at(-1);
  const project = (await listChatProjects()).find(({ id }) => id === projectId);
  const folder = project?.workingFolder ?? project?.sandboxPath;
  return folder ? shells.get(folder) : undefined;
}

/** The server asked for the terminal's last lines on behalf of the model. */
export async function answerTerminalRead(asked: unknown, chat: string, projectId: string | null): Promise<void> {
  const { id, session_id: session } = (asked ?? {}) as Record<string, unknown>;
  if (typeof id !== "string" || !id) return;
  const shell = await shellFor(chat, projectId).catch(() => undefined);
  if (!shell) await new Promise((resolve) => setTimeout(resolve, OTHERS_FIRST_MS));
  const result = shell
    ? { ok: true, folder: shell.folder, text: lastLines(shell.terminal.buffer.active, linesAsked(asked)) }
    : { ok: false };
  // No second try: the server waits for seconds only, and says that no terminal is open.
  await authFetch("/api/inference/browser-action-result", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ action_id: id, session_id: typeof session === "string" ? session : "", result }),
    signal: AbortSignal.timeout(POST_TIMEOUT_MS),
  }).catch(() => undefined);
}
