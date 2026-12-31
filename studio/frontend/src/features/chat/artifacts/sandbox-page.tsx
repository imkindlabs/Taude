// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

"use client";

import { authFetch } from "@/features/auth";
import { embedSandboxFiles } from "@/components/assistant-ui/sandbox-html-parts";
import { loadSandboxFile } from "@/components/assistant-ui/link-context-menu";
import {
  type StillWanted,
  autoOpenClaimKey,
  createSandboxHtmlOpener,
  sandboxHtmlAutoOpens,
} from "@/components/assistant-ui/sandbox-html-open";
import {
  AUTO_OPEN_MAX_BYTES,
  EXTERNAL_PAGE_MAX_BYTES,
  sandboxHtmlAutoOpen,
} from "@/components/assistant-ui/sandbox-html-preview";
import {
  browserPanelAvailable,
  openHtmlInBrowser,
  rereadFileWith,
  useBrowserPanelAvailable,
  useBrowserPrefsStore,
  useBrowserStore,
} from "@/features/browser";
import { appSessionStartedAt } from "@/lib/app-session-start";
import { useAuiState } from "@assistant-ui/react";
import { useEffect, useRef } from "react";
import { PageOpenError, openInDefaultBrowser } from "./default-browser-page";

const opener = createSandboxHtmlOpener({
  load: loadSandboxFile,
  openPage: ({ sandbox, ...page }) => {
    rereadFileWith(`html:${page.key}`, (wanted) => opener.open({ ...sandbox, view: page.view, stillWanted: wanted }));
    openHtmlInBrowser({ sandbox, ...page });
  },
});

function whileThisChatShows(): StillWanted {
  const chat = useBrowserStore.getState().chat;
  return () => useBrowserStore.getState().chat === chat;
}

/** Beside the chat, or in the person's own browser where there is no room beside it. `failed` in their language. */
export async function openSandboxPage(sessionId: string, file: string, failed: string): Promise<void> {
  if (browserPanelAvailable()) {
    const result = await opener.open({ sessionId, file, view: "preview", stillWanted: whileThisChatShows() });
    if (!result.ok) throw new Error(failed);
    return;
  }
  // Synchronous in the click so the popup blocker allows the tab.
  await openInDefaultBrowser(async () => {
    const result = await opener.readText({ sessionId, file, maxBytes: EXTERNAL_PAGE_MAX_BYTES });
    if (!result.ok) throw new PageOpenError(failed);
    // The server checks its limit after adding its prelude; base64 is 4/3 of the image bytes.
    const limit = EXTERNAL_PAGE_MAX_BYTES - 64 * 1024;
    const room = Math.floor(((limit - new Blob([result.text]).size) * 3) / 4);
    const html = await embedSandboxFiles(result.text, { sessionId, file }, authFetch, { maxBytes: room, deadlineMs: 10_000 }).catch(() => result.text);
    // Images past the limit must not stop a page that fits on its own from opening.
    return new Blob([html]).size <= limit ? html : result.text;
  });
}

/** A page that opens beside the chat as it is written. `made`: the call that wrote it. */
export function SandboxHtmlOpens({ sessionId, file, made }: { sessionId: string; file: string; made: string }) {
  const messageCreatedAtMs = useAuiState(({ message }) =>
    message.createdAt instanceof Date ? message.createdAt.getTime() : null,
  );
  const autoOpen = sandboxHtmlAutoOpen({
    messageCreatedAtMs,
    appSessionStartedAtMs: appSessionStartedAt(),
    htmlFileCount: 1,
    fileSizeBytes: null,
    panelAvailable: useBrowserPanelAvailable(),
    openFilesInBrowser: useBrowserPrefsStore((state) => state.openFilesInBrowser),
  });
  const claim = autoOpenClaimKey(made, null, sessionId, file);
  // Once per page: the registry outlives this mount.
  const attempted = useRef(false);
  useEffect(() => {
    if (autoOpen === "never" || autoOpen === "wait" || attempted.current) return;
    attempted.current = true;
    // A declined page takes its claim too, so turning the preference on later opens nothing old.
    if (!sandboxHtmlAutoOpens.claim(claim) || autoOpen === "declined") return;
    void opener.open({
      sessionId,
      file,
      view: "preview",
      stillWanted: whileThisChatShows(),
      maxBytes: AUTO_OPEN_MAX_BYTES,
    });
  }, [autoOpen, claim, file, sessionId]);
  return null;
}
