// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { messageTimestamp } from "@/lib/message-timestamp";
import { useAuiState } from "@assistant-ui/react";
import type { FC } from "react";
import { MessageWhen } from "./message-when";

export const UserMessageTime: FC = () => {
  const createdAt = useAuiState(({ message }) => messageTimestamp(message));
  return createdAt === undefined ? null : <MessageWhen at={createdAt} />;
};
