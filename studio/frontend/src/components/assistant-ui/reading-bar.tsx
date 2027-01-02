// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useAuiState } from "@assistant-ui/react";
import { type FC, Suspense, lazy, useEffect, useSyncExternalStore } from "react";
import { useChatActive } from "@/features/chat";
import { activeReading, registerStopReadingButton, subscribeActiveSpeech } from "@/features/chat/voice/active-speech";

const ReadingPlayer = lazy(() => import("./reading-player"));

const Bar: FC<{ wanted: boolean; messageId?: string }> = ({ wanted, messageId }) => {
  const session = useSyncExternalStore(subscribeActiveSpeech, activeReading);
  const shown = useChatActive() && session !== null && wanted;
  useEffect(() => (shown ? registerStopReadingButton() : undefined), [shown]);
  if (!shown) return null;
  return (
    <div className="pb-[calc(8px*var(--ui-space-scale,1))]">
      <Suspense fallback={null}>
        <ReadingPlayer session={session} messageId={messageId} />
      </Suspense>
    </div>
  );
};

/** Over the message box of the chat that is read. On other pages the player is in the corner. */
export const ReadingBar: FC = () => {
  const messageId = useAuiState(({ thread }) => thread.speech?.messageId);
  return <Bar wanted={messageId !== undefined} messageId={messageId} />;
};

/** Over the one message box of Compare, whichever side is read. */
export const CompareReadingBar: FC = () => <Bar wanted={true} />;
