// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { translate } from "@/i18n";
import { isTauri } from "@/lib/api-base";
import { OWN_CHAT, askMainWindow, nameOfChat } from "@/lib/own-window";
import { toast } from "@/lib/toast";
import { getStoredChatThread } from "./chat-history-storage";

/** Opens a chat in a window of its own, or brings the one it has to the front. False if it could not. */
export async function openInOwnWindow(threadId: string, title: string): Promise<boolean> {
  const name = nameOfChat(threadId);
  if (!name) return false;
  if (!isTauri) {
    const page = `/chat?thread=${encodeURIComponent(threadId)}`;
    const opened = window.open(page, name, "popup,width=760,height=860");
    opened?.focus();
    return opened !== null;
  }
  const { invoke } = await import("@tauri-apps/api/core");
  try {
    await invoke("open_chat_window", { chat: threadId, title });
    return true;
  } catch (error) {
    toast.error(translate(error === "too-many" ? "chatMenu.tooManyWindows" : "chatMenu.windowFailed"));
    return false;
  }
}

async function closeThisWindow(): Promise<void> {
  if (!isTauri) return window.close();
  const { getCurrentWindow } = await import("@tauri-apps/api/window");
  await getCurrentWindow().close();
}

function inMainWindow(href: string): void {
  if (!isTauri) {
    window.open(href, "_blank");
    return;
  }
  askMainWindow({ go: href });
  void import("@tauri-apps/api/core").then(({ invoke }) => invoke("reveal_main_window")).catch(() => undefined);
}

/** From its own window back into the app. */
export async function backToMainWindow(): Promise<void> {
  inMainWindow(`/chat?thread=${encodeURIComponent(OWN_CHAT ?? "")}`);
  await closeThisWindow();
}

const stored = (id: string) => getStoredChatThread(id).catch(() => null);
const archivedBefore = OWN_CHAT ? stored(OWN_CHAT).then((thread) => Boolean(thread?.archived)) : null;

/** This window shows its chat only: any other page opens in the main one, and it goes with its chat. */
export async function leaveOwnChat(href: string): Promise<void> {
  if (!OWN_CHAT) return;
  const thread = await stored(OWN_CHAT);
  if (thread === undefined || (thread?.archived && !(await archivedBefore))) await closeThisWindow();
  else inMainWindow(href);
}
