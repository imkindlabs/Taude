// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** The websites that are being built on this computer. They open beside the chat, not in another browser. */

import { authFetch } from "@/features/auth/api";
import { openExternalLink } from "@/lib/open-link";
import { localOriginGranted, openAllowedLocalTab, useNativeBrowser } from "./native-support";
import { nativeAction } from "./native-view";
import { currentEntry, useBrowserStore } from "./store";
import { type BuiltWebsite, builtAddress, readWebsites } from "./website-address";

export async function builtWebsites(): Promise<BuiltWebsite[]> {
  const response = await authFetch("/api/inference/tool-tasks/websites");
  return response.ok ? readWebsites(await response.json()) : [];
}

/** In a tab of `chat` that shows it already, or else in one of its own. */
export async function openBuiltWebsite(url: string, chat = useBrowserStore.getState().chat): Promise<void> {
  if (!useNativeBrowser.getState().enabled) return openExternalLink(url);
  const store = useBrowserStore.getState();
  const tab = store.tabs.find((one) => one.chat === chat && localOriginGranted(one.id, url));
  if (!tab) {
    await openAllowedLocalTab(chat, url);
    return;
  }
  const entry = currentEntry(tab);
  if (entry?.kind !== "web" || entry.url !== url) store.navigate(tab.id, { url });
  store.revealIn(chat, tab.id);
}

/** A link in a chat to this computer. Whatever Bleep knows nothing of goes to the person's own browser, as before. */
export async function openLocalLink(url: string): Promise<void> {
  try {
    const known = builtAddress(url, await builtWebsites());
    if (known) return await openBuiltWebsite(known);
  } catch {
    // It still opens, only not here.
  }
  openExternalLink(url);
}

/** Shown anew once the model has changed files: a page that does not watch them would go on showing the old one. */
export function refreshBuiltWebsites(sites: readonly BuiltWebsite[], chat = useBrowserStore.getState().chat): void {
  for (const tab of useBrowserStore.getState().tabs) {
    const entry = currentEntry(tab);
    if (tab.chat !== chat || entry?.kind !== "web") continue;
    const page = tab.displayUrl ?? entry.url;
    if (/^https?:/i.test(page) && builtAddress(page, sites)) nativeAction(tab.id, "reload");
  }
}
