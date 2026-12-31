// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useMessageMemo } from "@/components/assistant-ui/use-message-memo";
import { isPreviewableHtml, sandboxHtmlOpenKey } from "@/components/assistant-ui/sandbox-html-preview";
import { LineCounts } from "@/components/line-counts";
import { Spinner } from "@/components/ui/spinner";
import { rereadPagesInBrowser } from "@/features/browser";
import { KIND_ICONS, fileKind } from "@/features/library";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { ChevronRightStandardIcon } from "@/lib/chevron-icons";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";
import { useAui, useAuiState } from "@assistant-ui/react";
import { PlusMinusSquare01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { rewindChatThread } from "../api/rewind-api";
import { SandboxHtmlOpens } from "../artifacts/sandbox-page";
import { useInCode } from "../chat-project-scope";
import { type EditedFile, editsByFile, foundEdits } from "../lib/chat-edits";
import { useEditsStore } from "../stores/chat-edits-store";
import { useUndoneAnswers } from "../stores/undone-answers-store";
import { isThreadIncognito } from "../utils/chat-history-storage";
import { rewindChangedCount } from "../utils/rewind";
import { REWIND_NOTE, undoneNote } from "../utils/rewind-note";
import { openEditedFile, rereadProject, useFilesProjectId } from "./chat-files-menu";
import { MadeFiles } from "./made-files";
import { openChanges } from "./git-common";

/** This many files are named at once; one more is shown rather than a line that says so. */
const NAMED = 3;

/** Under a finished answer: in Chat the files it made, in Code what it changed. */
export function AnswerFiles() {
  const inCode = useInCode();
  return (
    <>
      <MadeFiles onlyPictures={inCode} />
      {inCode ? <ChangedFiles /> : null}
    </>
  );
}

/** The files it changed, how much, and the way back. */
function ChangedFiles() {
  const found = useMessageMemo(
    (message) => foundEdits([message], message),
    [],
    (a, b) => a.length === b.length && a.every((edit, index) => edit === b[index]),
  );
  const session = useEditsStore((state) => state.session);
  // Oldest first, as the answer tells it.
  const files = useMemo(() => editsByFile(found, session).reverse(), [found, session]);
  const over = useAuiState(({ message }) => {
    const status = message.status?.type;
    return status !== "running" && status !== "requires-action";
  });
  // A page opens as soon as it is written, often before the styles and scripts it names.
  const changes = useRef(found.length);
  useEffect(() => {
    if (changes.current === found.length) return;
    changes.current = found.length;
    if (!over) rereadPagesInBrowser(sandboxHtmlOpenKey(session, ""));
  }, [found.length, over, session]);
  if (files.length === 0) return null;
  return (
    <>
      {files.map(({ path, edits }) => {
        const made = edits.filter((edit) => edit.created).at(-1);
        return made && isPreviewableHtml(path) ? (
          <SandboxHtmlOpens key={made.id} sessionId={session} file={path} made={made.id} />
        ) : null;
      })}
      {over && <FileList files={files} />}
    </>
  );
}

function FileList({ files }: { files: readonly EditedFile[] }) {
  const t = useT();
  const projectId = useFilesProjectId();
  const isLast = useAuiState(({ message }) => message.isLast);
  const [all, setAll] = useState(false);
  const { undone, busy, run } = useUndo();
  const shown = all || files.length <= NAMED + 1 ? files : files.slice(0, NAMED);
  const open = (file: EditedFile, view: "preview" | "changes") =>
    void openEditedFile(projectId, file, view).catch(() =>
      toast.error(t("browser.surfaces.editsOpenFailed", { name: file.name })),
    );
  const undoButton = run && (
    <Action title={undone ? undefined : t("chatExtras.edits.undoHint")} busy={busy} onClick={run}>
      {t(undone ? "chatExtras.edits.redo" : "rewind.undo")}
    </Action>
  );
  const made = files.every(({ edits }) => edits.some((edit) => edit.created));
  const did = made ? "chatExtras.activity.create.group" : "chatExtras.activity.edit.group";
  const sum = (key: "added" | "removed") => files.reduce((total, file) => total + file[key], 0);
  return (
    <div data-slot="answer-files" className="mt-4 overflow-hidden rounded-lg border border-border text-sm">
      {files.length > 1 && (
        <Row
          icon={PlusMinusSquare01Icon}
          label={t(undone ? "rewind.restoredMany" : did, { count: files.length })}
          actions={undoButton}
          added={sum("added")}
          removed={sum("removed")}
          undone={undone}
          onOpen={() => openChanges(isLast ? "latest" : "chat")}
        />
      )}
      {shown.map((file) => (
        <Row
          key={file.path}
          icon={KIND_ICONS[fileKind({ name: file.name, contentType: "" })]}
          label={file.name}
          title={file.path}
          actions={
            <>
              {!undone && isPreviewableHtml(file.path) && (
                <Action onClick={() => open(file, "preview")}>{t("browser.file.preview")}</Action>
              )}
              {files.length === 1 && undoButton}
            </>
          }
          added={file.added}
          removed={file.removed}
          undone={undone}
          onOpen={() => open(file, "changes")}
        />
      ))}
      {files.length > shown.length && (
        <button
          type="button"
          onClick={() => setAll(true)}
          className="flex h-8 w-full cursor-pointer items-center ps-9 text-muted-foreground transition-colors hover:bg-accent/50 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
        >
          {t("chatExtras.edits.showMore", { count: files.length - shown.length })}
        </button>
      )}
    </div>
  );
}

function Row({
  icon,
  label,
  title,
  actions,
  added,
  removed,
  undone,
  onOpen,
}: {
  icon: IconSvgElement;
  label: string;
  title?: string;
  actions: ReactNode;
  added: number;
  removed: number;
  undone: boolean;
  onOpen: () => void;
}) {
  return (
    <div className="relative flex h-8 items-center gap-2.5 ps-3 pe-2.5 transition-colors hover:bg-accent/50">
      <button
        type="button"
        aria-label={title ?? label}
        title={title}
        onClick={onOpen}
        className="absolute inset-0 cursor-pointer rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
      />
      <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-3.5 shrink-0 text-muted-foreground" />
      <span dir="auto" className={cn("min-w-0 flex-1 truncate text-left", undone && "text-muted-foreground")}>
        {label}
      </span>
      {actions}
      <LineCounts added={added} removed={removed} className={cn(undone && "line-through opacity-60")} />
      <HugeiconsIcon
        icon={ChevronRightStandardIcon}
        strokeWidth={1.75}
        className="size-3.5 shrink-0 text-muted-foreground"
      />
    </div>
  );
}

function Action({
  title,
  busy = false,
  onClick,
  children,
}: {
  title?: string;
  busy?: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      title={title}
      disabled={busy}
      onClick={onClick}
      className="relative flex h-6 shrink-0 cursor-pointer items-center gap-1.5 rounded-md px-1.5 text-muted-foreground transition-colors hover:bg-accent hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default"
    >
      {busy && <Spinner className="size-3" />}
      {children}
    </button>
  );
}

/** `run` only for the last answer: later ones build on the files of an earlier one. */
function useUndo(): { undone: boolean; busy: boolean; run: (() => void) | null } {
  const t = useT();
  const aui = useAui();
  const threadId = useAuiState(({ threadListItem }) => threadListItem.remoteId);
  // The server files the changes of a turn under the message that asked for it.
  const turn = useAuiState(({ message }) => message.parentId);
  const able = useAuiState(({ thread, message }) => message.isLast && !thread.isRunning);
  const last = useUndoneAnswers(({ byTurn }) => (turn ? byTurn[turn] : undefined));
  const [changed, setChanged] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const asks = able && !last && threadId && !isThreadIncognito(threadId) ? threadId : null;
  useEffect(() => {
    if (!asks || !turn) return;
    let gone = false;
    rewindChatThread(asks, { turn_ids: [turn], dry_run: true }).then(
      (would) => {
        if (!gone && rewindChangedCount(would) > 0) setChanged(turn);
      },
      () => undefined,
    );
    return () => {
      gone = true;
    };
  }, [asks, turn]);
  const undone = last?.undone ?? false;
  const next = last?.next ?? (changed === turn ? turn : null);
  const run = async (thread: string, asked: string, rewinds: string) => {
    setBusy(true);
    try {
      const result = await rewindChatThread(thread, { turn_ids: [rewinds], dry_run: false });
      const theirs = result.conflicts.length ? t("rewind.changedSince", { files: result.conflicts.map((path) => path.split(/[\\/]/).pop()).join(", ") }) : undefined;
      if (rewindChangedCount(result) === 0) throw new Error(theirs ?? result.errors[0]);
      const note = undone ? null : undoneNote(result);
      aui.thread().composer().setQuote(note ? { text: note, messageId: REWIND_NOTE } : undefined);
      useUndoneAnswers.getState().set(asked, { next: result.undo_turn_id ?? rewinds, undone: !undone });
      rereadProject();
      const skipped = result.conflicts.length + result.untracked.length + result.errors.length;
      if (skipped > 0) toast.warning(t("rewind.filesNotRestored", { count: skipped }), { description: theirs });
    } catch (error) {
      toast.error(t(undone ? "rewind.undoFailed" : "rewind.restoreFailed"), {
        description: error instanceof Error ? error.message : undefined,
      });
    } finally {
      setBusy(false);
    }
  };
  return { undone, busy, run: able && threadId && turn && next ? () => void run(threadId, turn, next) : null };
}
