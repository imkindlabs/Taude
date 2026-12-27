// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { copyToClipboard } from "@/lib/copy-to-clipboard";
import { toast } from "@/lib/toast";
import { TemporaryChatIcon } from "@/lib/temporary-chat-icon";
import { cn } from "@/lib/utils";
import { useAui, useAuiState } from "@assistant-ui/react";
import { BookmarkIcon } from "@/lib/hugeicons-derived";
import {
  MoreHorizontalIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useEffect, useId, useState } from "react";
import { create } from "zustand";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { usePromptQueueUI } from "../stores/prompt-queue-ui-store";
import { saveTemporaryChat } from "../utils/save-temporary-chat";
import {
  buildConversationMarkdown,
  contentBlocksToMarkdownBlocks,
  renderConversationBlocks,
} from "../utils/conversation-markdown";
import { redactThen } from "../utils/redact-chat";
import { CHAT_MENU, FindInChatItem } from "./chat-header-menu";

export const SKIP_SAVE_TEMPORARY_CONFIRM_KEY = "unsloth_chat_skip_save_temporary_confirm";

function skipConfirm(): boolean {
  try {
    return localStorage.getItem(SKIP_SAVE_TEMPORARY_CONFIRM_KEY) === "1";
  } catch {
    return false;
  }
}

function rememberSkipConfirm(): void {
  try {
    localStorage.setItem(SKIP_SAVE_TEMPORARY_CONFIRM_KEY, "1");
  } catch {
    // Private mode: the popup just keeps showing.
  }
}

type SaveTarget = {
  hasMessages: boolean;
  running: boolean;
  queued: boolean;
  save: () => Promise<void>;
  markdown: () => string;
};

const useSaveTarget = create<{ target: SaveTarget | null }>(() => ({ target: null }));

export function TemporaryChatSaveBridge() {
  const aui = useAui();
  const incognito = useChatRuntimeStore((s) => s.incognito);
  const remoteId = useAuiState(({ threadListItem }) => threadListItem.remoteId);
  const hasMessages = useAuiState(({ thread }) => thread.messages.length > 0);
  const running = useAuiState(({ thread }) => thread.isRunning);
  // A queue keeps its temporary tag, so leaving a saved chat would still discard it.
  const queued = usePromptQueueUI((s) =>
    Object.values(s.byThreadId).some((entry) => entry.temporary),
  );

  useEffect(() => {
    if (!incognito) return;
    useSaveTarget.setState({
      target: {
        hasMessages: hasMessages && Boolean(remoteId),
        running,
        queued,
        save: () => saveTemporaryChat(aui),
        markdown: () =>
          buildConversationMarkdown(
            aui
              .thread()
              .getState()
              .messages.map((message) => ({
                role: message.role,
                content: renderConversationBlocks(
                  contentBlocksToMarkdownBlocks(message.content),
                ),
              })),
          ),
      },
    });
    return () => useSaveTarget.setState({ target: null });
  }, [aui, incognito, remoteId, hasMessages, running, queued]);

  return null;
}

/** A temporary chat's name in the top bar, with the way to keep it right beside it. */
export function TemporaryChatTitle({ onDiscard }: { onDiscard: () => void }) {
  const t = useT();
  const target = useSaveTarget((s) => s.target);
  const [open, setOpen] = useState(false);
  const [dontShowAgain, setDontShowAgain] = useState(false);
  const [saving, setSaving] = useState(false);
  const checkboxId = useId();

  if (!target?.hasMessages) return null;
  const canSave = !target.running && !target.queued && !saving;

  const save = async () => {
    setSaving(true);
    try {
      await target.save();
      if (dontShowAgain) rememberSkipConfirm();
      setOpen(false);
      toast.success(t("temporaryChat.saved"));
    } catch (error) {
      toast.error(t("temporaryChat.saveFailed"), {
        description: error instanceof Error ? error.message : String(error),
      });
    } finally {
      setSaving(false);
    }
  };
  const ask = () => {
    if (skipConfirm()) void save();
    else setOpen(true);
  };
  const copyMarkdown = async () => {
    if (await copyToClipboard(target.markdown())) toast.success(t("translate.copied"));
    else toast.error(t("settings.apiKeys.copyFailed"));
  };

  return (
    <>
      <span
        data-find-skip=""
        className="ms-1 flex h-[var(--studio-chat-control-height,34px)] min-w-0 items-center gap-0.5"
      >
        <span className="flex min-w-0 items-center gap-2 px-2 text-ui-13p5 font-medium text-foreground">
          <HugeiconsIcon icon={TemporaryChatIcon} strokeWidth={1.75} className="size-4 shrink-0" />
          <span className="truncate">{t("welcome.temporaryChat")}</span>
        </span>
        <DropdownMenu>
          <DropdownMenuTrigger asChild={true}>
            <button
              type="button"
              aria-label={`${t("chatMenu.more")}: ${t("welcome.temporaryChat")}`}
              className="chat-title-trigger flex size-[calc(28px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-nav-surface-hover hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring aria-expanded:bg-nav-surface-hover aria-expanded:text-foreground"
            >
              <HugeiconsIcon icon={MoreHorizontalIcon} strokeWidth={2} className="size-icon" />
            </button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="start" sideOffset={6} className={cn(CHAT_MENU, "w-56 data-[align=start]:ml-0")}>
            <DropdownMenuItem disabled={!canSave} onSelect={ask}>
              {t("temporaryChat.save")}
            </DropdownMenuItem>
            <FindInChatItem />
            <DropdownMenuItem onSelect={() => void copyMarkdown()}>{t("browser.surfaces.planCopy")}</DropdownMenuItem>
            <DropdownMenuSeparator className="mx-3" />
            <DropdownMenuItem variant="destructive" onSelect={() => redactThen(onDiscard)}>
              {t("common.delete")}
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
        <button
          type="button"
          disabled={!canSave}
          onClick={ask}
          className="ms-1 flex h-[calc(26px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center gap-1.5 rounded-md bg-wash-10 px-2.5 text-ui-12p5 font-medium text-foreground transition-colors hover:bg-wash-15 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring disabled:cursor-default disabled:opacity-50"
        >
          <HugeiconsIcon icon={BookmarkIcon} strokeWidth={1.75} className="size-3.5" />
          {t("temporaryChat.save")}
        </button>
      </span>
      <Dialog
        open={open}
        onOpenChange={(next) => {
          if (!saving) setOpen(next);
          if (!next) setDontShowAgain(false);
        }}
      >
        <DialogContent className="corner-squircle dialog-soft-surface sm:max-w-md" showCloseButton={!saving}>
          <DialogHeader className="gap-3">
            <DialogTitle>{t("temporaryChat.saveTitle")}</DialogTitle>
            <DialogDescription>{t("temporaryChat.saveDescription")}</DialogDescription>
          </DialogHeader>
          <DialogFooter className="flex-wrap items-center gap-2 sm:justify-between">
            <label
              htmlFor={checkboxId}
              className="text-muted-foreground flex cursor-pointer items-center gap-2 text-sm"
            >
              <Checkbox
                id={checkboxId}
                checked={dontShowAgain}
                onCheckedChange={(checked) => setDontShowAgain(checked === true)}
                disabled={saving}
              />
              {t("permissionMenu.banner.dontShowAgain")}
            </label>
            <div className="flex gap-2">
              <Button type="button" variant="ghost" onClick={() => setOpen(false)} disabled={saving}>
                {t("temporaryChat.keep")}
              </Button>
              <Button type="button" onClick={() => void save()} disabled={saving}>
                {t(saving ? "common.saving" : "temporaryChat.save")}
              </Button>
            </div>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
