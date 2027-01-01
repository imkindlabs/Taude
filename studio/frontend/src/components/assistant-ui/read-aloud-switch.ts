// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import type { useT } from "@/i18n";
import { useVoiceSettingsStore } from "@/features/settings";
import { toast } from "@/lib/toast";

/** One place for the switch in the + menu, the player and the shortcut, so each says the same. */
export function setReadsAloud(on: boolean, t: ReturnType<typeof useT>): void {
  const voice = useVoiceSettingsStore.getState();
  voice.setAutoReadAloud(on);
  // Without it there is nothing that could read.
  if (on) voice.setTtsEnabled(true);
  toast(t(on ? "messageActions.autoReadOn" : "messageActions.autoReadOff"), { id: "reads-aloud" });
}
