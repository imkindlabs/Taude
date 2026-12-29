// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ActionBarPrimitive, useAuiState } from "@assistant-ui/react";
import type { FC, PropsWithChildren } from "react";
import { useT } from "@/i18n";
import { UserMessageTime } from "./user-message-time";

/** The server sent this one, not the user: what for. */
const SentByItself: FC = () => {
  const t = useT();
  const checks = useAuiState(({ message }) => message.metadata.custom.auto === "checks");
  if (!checks) return null;
  return (
    <span className="aui-user-message-auto min-w-0 select-none px-1 text-ui-11p5 text-muted-foreground">
      {t("messageActions.sentForChecks")}
    </span>
  );
};

/** Use the message's full width, independently of the bubble's 80% limit. */
export const UserMessageFooter: FC<PropsWithChildren> = ({ children }) => (
  <div className="aui-user-message-footer message-row mt-2 flex w-full min-w-0 flex-wrap items-center justify-end gap-y-1">
    {children}
  </div>
);

/** showTime false: the message already shows its time elsewhere, as a character chat's name line does. */
export const UserMessageActionBar: FC<PropsWithChildren<{ showTime?: boolean }>> = ({ children, showTime = true }) => (
  <ActionBarPrimitive.Root
    autohide="never"
    className="aui-user-action-bar-root contents text-chat-icon-fg"
  >
    <SentByItself />
    {showTime ? <UserMessageTime /> : null}
    <div className="aui-user-action-controls message-row-buttons shrink-0">
      {children}
    </div>
  </ActionBarPrimitive.Root>
);
