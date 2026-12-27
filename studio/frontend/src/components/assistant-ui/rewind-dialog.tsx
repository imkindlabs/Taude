// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { useAui, useAuiState } from "@assistant-ui/react";
import { FileValidationIcon as FileKeepIcon, RotateCcwIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { type FC, useEffect, useMemo, useState } from "react";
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
import { Label } from "@/components/ui/label";
import {
  collectRewindTurnIds,
  isThreadIncognito,
  type RewindMode,
  type RewindResult,
  rewindChangedCount,
  rewindChatThread,
  rewindPickerEntries,
  rewindSkippedCount,
  rewindTouchesConversation,
  rewindTouchesFiles,
  useChatPreferencesStore,
  useRewindDialogStore,
} from "@/features/chat";
import { rewindConversation } from "@/features/chat/utils/rewind-chat";
import { useT } from "@/i18n";
import { toast } from "@/lib/toast";

type Translate = ReturnType<typeof useT>;

type DryRun =
  | { state: "loading" }
  | { state: "done"; result: RewindResult | null }
  | { state: "error"; message: string };

const errorMessage = (error: unknown) =>
  error instanceof Error ? error.message : String(error);

/** For files that went back while the chat stays: the only case without a line that takes it back. */
function toastFiles(t: Translate, remoteId: string, result: RewindResult) {
  const changed = rewindChangedCount(result);
  const skipped = rewindSkippedCount(result) + result.errors.length;
  const undoTurn = result.undo_turn_id;
  const undo = () =>
    rewindChatThread(remoteId, { turn_ids: [undoTurn ?? ""], dry_run: false }).then(
      (undone) =>
        rewindChangedCount(undone) === 0 ? toast.error(t("rewind.undoFailed")) : toast.success(t("rewind.undone")),
      (error: unknown) => toast.error(t("rewind.undoFailed"), { description: errorMessage(error) }),
    );
  toast.success(changed === 1 ? t("rewind.restoredOne") : t("rewind.restoredMany", { count: changed }), {
    ...(skipped > 0 ? { description: t("rewind.skippedCount", { count: skipped }) } : {}),
    ...(undoTurn ? { action: { label: t("rewind.undo"), onClick: () => void undo() } } : {}),
  });
}

const FileList: FC<{ label?: string; files: string[] }> = ({ label, files }) =>
  files.length === 0 ? null : (
    <div className="grid gap-1">
      {label ? <p className="text-muted-foreground text-xs">{label}</p> : null}
      <ul className="max-h-24 overflow-y-auto font-mono text-muted-foreground text-xs leading-5">
        {files.map((file) => (
          <li key={file} className="truncate" title={file}>
            {file}
          </li>
        ))}
      </ul>
    </div>
  );

/** Mounted once per Thread; handles requests addressed to this thread's list item. */
export const RewindDialog: FC = () => {
  const threadKey = useAuiState(({ threadListItem }) => threadListItem.id);
  const request = useRewindDialogStore((s) => s.request);
  const closeRewind = useRewindDialogStore((s) => s.closeRewind);
  // Unmounts on close, so each request starts from a fresh read of the branch.
  return request !== null && request.threadKey === threadKey ? (
    <RewindFlow
      key={request.messageId ?? ""}
      initialMessageId={request.messageId}
      onClose={closeRewind}
    />
  ) : null;
};

const RewindFlow: FC<{
  initialMessageId: string | null;
  onClose: () => void;
}> = ({ initialMessageId, onClose }) => {
  const aui = useAui();
  const [messageId, setMessageId] = useState(initialMessageId);
  // Read once: subscribing would re-render this dialog on every streamed token.
  const branch = useMemo(() => aui.thread().getState().messages, [aui]);
  const entries = useMemo(() => rewindPickerEntries(branch), [branch]);

  if (messageId === null) {
    return (
      <RewindPicker
        entries={entries}
        onPick={setMessageId}
        onClose={onClose}
      />
    );
  }
  return (
    <RewindChoices
      key={messageId}
      messageId={messageId}
      turnIds={collectRewindTurnIds(branch, messageId)}
      // Somebody who opened the list wants to choose.
      alwaysAsk={initialMessageId === null}
      onBack={initialMessageId === null ? () => setMessageId(null) : undefined}
      onClose={onClose}
    />
  );
};

const RewindPicker: FC<{
  entries: { id: string; preview: string; text: string }[];
  onPick: (id: string) => void;
  onClose: () => void;
}> = ({ entries, onPick, onClose }) => {
  const t = useT();
  return (
    <Dialog open={true} onOpenChange={(next) => !next && onClose()}>
      <DialogContent className="corner-squircle dialog-soft-surface gap-5 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-ui-21">{t("rewind.title")}</DialogTitle>
          <DialogDescription>{t("rewind.pickDescription")}</DialogDescription>
        </DialogHeader>
        {entries.length === 0 ? (
          <p className="text-muted-foreground">{t("rewind.pickEmpty")}</p>
        ) : (
          <ul className="grid max-h-80 gap-1 overflow-y-auto">
            {entries.map((entry) => (
              <li key={entry.id}>
                <button
                  type="button"
                  onClick={() => onPick(entry.id)}
                  className="w-full truncate rounded-md px-3 py-2 text-left hover:bg-accent focus-visible:bg-accent outline-none"
                >
                  {entry.preview || (
                    <span className="text-muted-foreground">
                      {t("rewind.attachmentOnly")}
                    </span>
                  )}
                </button>
              </li>
            ))}
          </ul>
        )}
      </DialogContent>
    </Dialog>
  );
};

const RewindChoices: FC<{
  messageId: string;
  turnIds: string[];
  alwaysAsk: boolean;
  onBack?: () => void;
  onClose: () => void;
}> = ({ messageId, turnIds, alwaysAsk, onBack, onClose }) => {
  const t = useT();
  const aui = useAui();
  const remoteId = useAuiState(({ threadListItem }) => threadListItem.remoteId);
  const usual = useChatPreferencesStore((s) => s.rewindFiles);
  const setUsual = useChatPreferencesStore((s) => s.setRewindFiles);
  const [dontAsk, setDontAsk] = useState(false);
  // A temporary chat keeps no file history (and has no row the route can find).
  const tracked = Boolean(remoteId) && !isThreadIncognito(remoteId ?? "");
  const [dryRun, setDryRun] = useState<DryRun>(
    tracked && turnIds.length > 0
      ? { state: "loading" }
      : { state: "done", result: null },
  );
  const [busy, setBusy] = useState(false);
  const turnKey = turnIds.join("\n");

  useEffect(() => {
    if (!remoteId || !tracked || turnKey === "") return;
    let cancelled = false;
    rewindChatThread(remoteId, { turn_ids: turnKey.split("\n"), dry_run: true }).then(
      (result) => {
        if (!cancelled) setDryRun({ state: "done", result });
      },
      (error: unknown) => {
        if (!cancelled) setDryRun({ state: "error", message: errorMessage(error) });
      },
    );
    return () => {
      cancelled = true;
    };
  }, [remoteId, tracked, turnKey]);

  const result = dryRun.state === "done" ? dryRun.result : null;
  // Rows can exist with nothing left to put back (right after a rewind): that is no change.
  const hasChanges = result !== null && rewindChangedCount(result) > 0;

  const rewind = async (mode: RewindMode) => {
    if (aui.thread().getState().isRunning) {
      toast.error(t("rewind.waitForResponse"));
      onClose();
      return;
    }
    let outcome = result;
    if (rewindTouchesFiles(mode) && remoteId) {
      setBusy(true);
      try {
        outcome = await rewindChatThread(remoteId, { turn_ids: turnIds, dry_run: false });
      } catch (error) {
        setBusy(false);
        toast.error(t("rewind.restoreFailed"), { description: errorMessage(error) });
        return;
      }
      if (rewindChangedCount(outcome) === 0) {
        setBusy(false);
        toast.error(t("rewind.restoreFailed"), {
          description: t("rewind.skippedCount", { count: rewindSkippedCount(outcome) + outcome.errors.length }),
        });
        return;
      }
    }
    if (dontAsk && mode !== "files") setUsual(mode === "both" ? "undo" : "keep");
    if (!rewindTouchesConversation(mode)) {
      if (remoteId && outcome) toastFiles(t, remoteId, outcome);
    } else {
      rewindConversation(aui, messageId, { result: outcome, kept: mode === "conversation" });
    }
    onClose();
  };

  // Nothing to choose: only the chat can go back, or the answer is known.
  const known: RewindMode | null =
    dryRun.state === "loading"
      ? null
      : !hasChanges
        ? "conversation"
        : alwaysAsk || usual === "ask"
          ? null
          : usual === "undo"
            ? "both"
            : "conversation";
  // biome-ignore lint/correctness/useExhaustiveDependencies: fires once, when the check settles.
  useEffect(() => {
    if (!known) return;
    if (dryRun.state === "error") {
      toast.error(t("rewind.checkFailed", { error: dryRun.message }));
    }
    // Files changed since, but none can be put back: say so, or the rewind reads as a full restore.
    const skipped = result ? result.conflicts.length + result.untracked.length : 0;
    if (skipped > 0 && !hasChanges) {
      toast.warning(t("rewind.filesNotRestored", { count: skipped }));
    }
    void rewind(known);
  }, [known]);

  if (known || !hasChanges || result === null) return null;

  const files = [...result.restored, ...result.recreated, ...result.deleted];
  return (
    <Dialog open={true} onOpenChange={(next) => !next && !busy && onClose()}>
      <DialogContent className="corner-squircle dialog-soft-surface gap-4 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-ui-18">{t("rewind.toHere")}</DialogTitle>
          <DialogDescription>{t("rewind.toHereDescription")}</DialogDescription>
        </DialogHeader>
        <div className="grid gap-2 text-sm">
          <p>{files.length === 1 ? t("rewind.changedOne") : t("rewind.changedMany", { count: files.length })}</p>
          <FileList files={files} />
          <FileList label={t("rewind.conflicts")} files={result.conflicts} />
          <FileList label={t("rewind.untracked")} files={result.untracked} />
        </div>
        <div className="grid gap-2">
          <Choice
            icon={RotateCcwIcon}
            title={t("rewind.undoFiles")}
            detail={t("rewind.undoFilesDetail")}
            disabled={busy}
            onPick={() => void rewind("both")}
          />
          <Choice
            icon={FileKeepIcon}
            title={t("rewind.keepFiles")}
            detail={t("rewind.keepFilesDetail")}
            disabled={busy}
            onPick={() => void rewind("conversation")}
          />
        </div>
        <Label className="flex items-center gap-2 font-normal text-muted-foreground text-sm">
          <Checkbox checked={dontAsk} onCheckedChange={(value) => setDontAsk(value === true)} disabled={busy} />
          {t("rewind.dontAsk")}
        </Label>
        <DialogFooter className="sm:justify-between">
          <Button variant="ghost" className="-ms-3 text-muted-foreground" onClick={() => void rewind("files")} disabled={busy}>
            {t("rewind.onlyFiles")}
          </Button>
          <Button variant="outline" onClick={onBack ?? onClose} disabled={busy}>
            {onBack ? t("rewind.back") : t("rewind.cancel")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
};

const Choice: FC<{
  icon: IconSvgElement;
  title: string;
  detail: string;
  disabled: boolean;
  onPick: () => void;
}> = ({ icon, title, detail, disabled, onPick }) => (
  <button
    type="button"
    disabled={disabled}
    onClick={onPick}
    className="flex w-full cursor-pointer items-start gap-3 rounded-lg border px-3.5 py-3 text-start outline-none transition-colors hover:bg-accent focus-visible:border-ring focus-visible:bg-accent disabled:opacity-50"
  >
    <HugeiconsIcon icon={icon} strokeWidth={1.75} className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
    <span className="grid gap-0.5">
      <span className="font-medium text-sm">{title}</span>
      <span className="text-muted-foreground text-xs leading-relaxed">{detail}</span>
    </span>
  </button>
);
