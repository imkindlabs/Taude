// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { HugeiconsIcon } from "@hugeicons/react";
import { DropdownMenuItem } from "@/components/ui/dropdown-menu";
import { useVoiceSettingsStore } from "@/features/settings";
import { useT } from "@/i18n";
import { ReadAloudIcon } from "@/lib/action-bar-icons";
import { PLUS_ITEM_DESCRIPTIONS, PlusItemText, plusOffText } from "./plus-menu-parts";
import { setReadsAloud } from "./read-aloud-switch";

export function ReadAloudMenuItem() {
  const t = useT();
  const on = useVoiceSettingsStore((state) => state.ttsEnabled && state.autoReadAloud);
  const label = t("settings.chat.menu.readAloud");
  return (
    <DropdownMenuItem className={on ? "text-switched-on font-medium" : undefined} onSelect={() => setReadsAloud(!on, t)}>
      <HugeiconsIcon icon={ReadAloudIcon} strokeWidth={2} />
      <PlusItemText label={label} description={on ? plusOffText(label) : PLUS_ITEM_DESCRIPTIONS.readAloud} />
    </DropdownMenuItem>
  );
}
