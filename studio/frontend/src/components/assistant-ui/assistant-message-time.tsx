// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { useChatPreferencesStore } from "@/features/chat";
import { replyFinishedTimestamp } from "@/lib/message-timestamp";
import { useAuiState } from "@assistant-ui/react";
import type { FC } from "react";
import { MessageWhen } from "./message-when";

/** Gated so an off reply mounts no assistant-ui selector; each runs per composer keystroke. */
export const AssistantMessageTime: FC = () => {
  const replyTimes = useChatPreferencesStore((state) => state.replyTimes);
  return replyTimes ? <ReplyTime /> : null;
};

const ReplyTime: FC = () => {
  const finishedAt = useAuiState(({ message }) => replyFinishedTimestamp(message));
  return finishedAt === undefined ? null : <MessageWhen at={finishedAt} className="ms-auto" />;
};
