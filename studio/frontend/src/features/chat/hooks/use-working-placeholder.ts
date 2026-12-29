// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { useChatPreferencesStore } from "@/features/chat/stores/chat-preferences-store";
import { isMacPlatform } from "@/features/settings/lib/keyboard-shortcuts";
import { useT } from "@/i18n";
import { composerShortcutLabels } from "../utils/composer-preferences";

/** What Enter does while a reply is being written, or null when there is nothing to say about it. */
export function useWorkingPlaceholder(working: boolean): string | null {
  const t = useT();
  const behavior = useChatPreferencesStore((s) => s.followUpBehavior);
  const shortcut = useChatPreferencesStore((s) => s.sendShortcut);
  if (!working) return null;
  const queues = behavior === "queue";
  // No keys to name on a phone.
  if (window.matchMedia("(pointer: coarse)").matches) {
    return t(queues ? "chatComposer.working.add" : "chatComposer.working.sendNow");
  }
  return t(queues ? "chatComposer.working.queueFirst" : "chatComposer.working.sendFirst", composerShortcutLabels(shortcut, isMacPlatform()));
}
