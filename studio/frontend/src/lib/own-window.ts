// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** A chat can have a window of its own. The window's name says which one, also after a reload. */
const NAME = /^chat-([A-Za-z0-9_-]{1,64})$/;

export const chatOfName = (name: string): string | null => NAME.exec(name)?.[1] ?? null;

/** Null for an id no window can be named after. */
export const nameOfChat = (threadId: string): string | null => {
  const name = `chat-${threadId}`;
  return NAME.test(name) ? name : null;
};

function nameOfThisWindow(): string {
  if (typeof window === "undefined") return "";
  const { __TAURI_INTERNALS__: tauri } = window as Window & {
    __TAURI_INTERNALS__?: { metadata?: { currentWindow?: { label?: string } } };
  };
  return tauri?.metadata?.currentWindow?.label ?? window.name ?? "";
}

/** The one chat this window is for, or null in the app's main window. */
export const OWN_CHAT: string | null = chatOfName(nameOfThisWindow());

/** What another window asks the main one to show. */
export type WindowRequest = { go: string } | { settings: string; entry?: { label: string; near?: string } };

const CHANNEL = "taude-windows";

export function askMainWindow(request: WindowRequest): void {
  const channel = new BroadcastChannel(CHANNEL);
  channel.postMessage(request);
  channel.close();
}

export function hearChatWindows(answer: (request: WindowRequest) => void): () => void {
  if (typeof BroadcastChannel === "undefined") return () => undefined;
  const channel = new BroadcastChannel(CHANNEL);
  channel.onmessage = ({ data }: MessageEvent<unknown>) => {
    const asked = data as { go?: unknown; settings?: unknown } | null;
    // A page of the app, never another site.
    if (typeof asked?.go === "string" ? /^\/(?![\\/])/.test(asked.go) : typeof asked?.settings === "string") {
      answer(asked as WindowRequest);
    }
  };
  return () => channel.close();
}
