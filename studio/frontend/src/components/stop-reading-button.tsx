// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { activeReading, stopActiveSpeech, subscribeActiveSpeech } from "@/features/chat/voice/active-speech";
import { useT } from "@/i18n";
import { VolumeMute02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useSyncExternalStore } from "react";
import { ReadingPlayer } from "./assistant-ui/reading-player";

export default function StopReadingButton() {
  const t = useT();
  const session = useSyncExternalStore(subscribeActiveSpeech, activeReading);
  if (session) {
    return (
      <div className="reading-player-corner">
        <ReadingPlayer session={session} />
      </div>
    );
  }
  return (
    <button
      type="button"
      onClick={stopActiveSpeech}
      className="menu-soft-surface menu-soft-edgeless glass-card pointer-events-auto relative flex h-9 shrink-0 items-center gap-1.5 rounded-md pl-2.5 pr-3 font-heading text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      <HugeiconsIcon
        icon={VolumeMute02Icon}
        strokeWidth={1.75}
        className="size-[calc(15px*var(--ui-space-scale,1))] text-destructive"
      />
      <span className="text-ui-12p5 font-medium">
        {t("messageActions.stopReading")}
      </span>
    </button>
  );
}
