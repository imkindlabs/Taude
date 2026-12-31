// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { FileContextMenu, loadSandboxFile } from "@/components/assistant-ui/link-context-menu";
import { saveSandboxFile } from "@/components/assistant-ui/sandbox-download";
import { isPreviewableHtml, sandboxHtmlOpenKey } from "@/components/assistant-ui/sandbox-html-preview";
import { sandboxFilePath } from "@/components/assistant-ui/sandbox-files";
import { useMessageMemo } from "@/components/assistant-ui/use-message-memo";
import { useSandboxImage } from "@/components/assistant-ui/use-sandbox-image";
import { Spinner } from "@/components/ui/spinner";
import { filesOpenInBrowser, openFileInBrowser } from "@/features/browser";
import { formatBytes } from "@/features/hub";
import { useT } from "@/i18n";
import { isDownloadCancelled } from "@/lib/native-files";
import { toast } from "@/lib/toast";
import { useAuiState } from "@assistant-ui/react";
import { Download01Icon, MoreHorizontalIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { type MouseEvent, useState } from "react";
import { SandboxHtmlOpens, openSandboxPage } from "../artifacts/sandbox-page";
import {
  ATTACHMENT_KIND_ICONS,
  ATTACHMENT_KIND_ICON_CLASS,
  attachmentFileKind,
  attachmentKindLabel,
} from "../lib/attachment-file-kind";
import { type MadeFile, madeFiles } from "../lib/made-files";
import { useEditsStore } from "../stores/chat-edits-store";
import { cn } from "@/lib/utils";

/** This many files are shown at once; one more is shown rather than a line that says so. */
const SHOWN = 4;

const sameFiles = (a: readonly MadeFile[], b: readonly MadeFile[]): boolean =>
  a.length === b.length &&
  a.every((file, index) => file.made === b[index]?.made && file.name === b[index]?.name && file.size === b[index]?.size);

/** Under a finished answer in Chat: the files it made, to open beside the chat and to save. In Code only the
 *  pictures it drew, since what else it made is a change to the project. */
export function MadeFiles({ onlyPictures }: { onlyPictures: boolean }) {
  const t = useT();
  const session = useEditsStore((state) => state.session);
  const files = useMessageMemo(
    (message) => madeFiles(message.parts, session).filter(({ picture }) => picture || !onlyPictures),
    [session, onlyPictures],
    sameFiles,
  );
  const over = useAuiState(({ message }) => {
    const status = message.status?.type;
    return status !== "running" && status !== "requires-action";
  });
  const [all, setAll] = useState(false);
  if (files.length === 0) return null;
  const pages = files.filter(({ name }) => isPreviewableHtml(name));
  const shown = all || files.length <= SHOWN + 1 ? files : files.slice(0, SHOWN);
  return (
    <>
      {pages.length === 1 && pages[0] ? (
        <SandboxHtmlOpens key={pages[0].made} sessionId={pages[0].sessionId} file={pages[0].name} made={pages[0].made} />
      ) : null}
      {over ? (
        <div
          data-slot="made-files"
          className="mt-4 w-full max-w-[calc(460px*var(--ui-space-scale,1))] divide-y divide-border overflow-hidden rounded-lg border border-border"
        >
          {shown.map((file) => (
            <MadeFileRow key={file.name} file={file} />
          ))}
          {files.length > shown.length ? (
            <button
              type="button"
              onClick={() => setAll(true)}
              className="flex h-8 w-full cursor-pointer items-center ps-3 text-muted-foreground text-sm transition-colors hover:bg-accent/50 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
            >
              {t("chatExtras.edits.showMore", { count: files.length - shown.length })}
            </button>
          ) : null}
        </div>
      ) : null}
    </>
  );
}

function MadeFileRow({ file: { name: path, size, sessionId, picture } }: { file: MadeFile }) {
  const t = useT();
  const [busy, setBusy] = useState<"open" | "save" | null>(null);
  const cut = path.lastIndexOf("/");
  const name = path.slice(cut + 1);
  const kind = attachmentFileKind(name, "");
  const about = [
    attachmentKindLabel(kind, name),
    size == null ? null : formatBytes(size),
    cut > 0 ? path.slice(0, cut) : null,
  ].filter(Boolean);

  const save = async () => {
    setBusy("save");
    try {
      await saveSandboxFile(sessionId, path, name);
    } catch (error) {
      if (!isDownloadCancelled(error)) toast.error(t("linkMenu.saveFailed"));
    } finally {
      setBusy(null);
    }
  };
  const open = async () => {
    const failed = t("linkMenu.openFailed", { name });
    if (!isPreviewableHtml(path) && !filesOpenInBrowser()) return save();
    setBusy("open");
    try {
      if (isPreviewableHtml(path)) {
        await openSandboxPage(sessionId, path, failed);
        return;
      }
      const blob = await loadSandboxFile(sessionId, path);
      openFileInBrowser({
        blob,
        name,
        contentType: blob.type && blob.type !== "application/octet-stream" ? blob.type : undefined,
        key: sandboxHtmlOpenKey(sessionId, path),
      });
    } catch {
      toast.error(failed);
    } finally {
      setBusy(null);
    }
  };

  const row = (
      <div
        data-chat-sandbox-path={sandboxFilePath(sessionId, path)}
        className="relative flex h-[calc(54px*var(--ui-space-scale,1))] items-center gap-3 ps-2.5 pe-2 transition-colors hover:bg-accent/50"
      >
        <button
          type="button"
          title={path}
          aria-label={t("linkMenu.openFile")}
          aria-description={name}
          disabled={busy === "open"}
          onClick={() => void open()}
          className="absolute inset-0 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring disabled:cursor-default"
        />
        <span className="flex size-[calc(34px*var(--ui-space-scale,1))] shrink-0 items-center justify-center rounded-md bg-wash-5">
          {busy === "open" ? (
            <Spinner className="size-4" />
          ) : (
            <HugeiconsIcon
              icon={ATTACHMENT_KIND_ICONS[kind] as IconSvgElement}
              strokeWidth={1.75}
              className={cn("size-[calc(18px*var(--ui-space-scale,1))]", ATTACHMENT_KIND_ICON_CLASS[kind])}
            />
          )}
        </span>
        <span className="min-w-0 flex-1 text-start">
          <span dir="auto" translate="no" className="block truncate font-medium text-sm">
            {name}
          </span>
          <span className="block truncate text-muted-foreground text-xs">{about.join(" · ")}</span>
        </span>
        <RowButton icon={MoreHorizontalIcon} label={t("browser.more")} onClick={openMenuBelow} />
        <RowButton icon={Download01Icon} label={t("common.save")} busy={busy === "save"} onClick={() => void save()} />
      </div>
  );
  return (
    <FileContextMenu
      file={{ name, load: () => loadSandboxFile(sessionId, path), open: () => void open(), sandbox: { sessionId, file: path } }}
    >
      {picture ? (
        <div>
          <Picture sessionId={sessionId} path={path} name={name} onOpen={() => void open()} />
          {row}
        </div>
      ) : (
        row
      )}
    </FileContextMenu>
  );
}

function Picture({ sessionId, path, name, onOpen }: { sessionId: string; path: string; name: string; onOpen: () => void }) {
  const { ref, state } = useSandboxImage(sandboxFilePath(sessionId, path));
  return (
    <button
      type="button"
      onClick={onOpen}
      className="block w-full cursor-pointer border-border border-b focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
    >
      <img
        ref={ref}
        src={state.status === "loaded" ? state.url : undefined}
        alt={name}
        className="max-h-[calc(420px*var(--ui-space-scale,1))] min-h-16 w-full object-contain"
      />
    </button>
  );
}

/** The row's right-click menu, from a button: what can be done with a file is not for those who guess. */
function openMenuBelow({ currentTarget }: MouseEvent<HTMLButtonElement>): void {
  const { left, bottom } = currentTarget.getBoundingClientRect();
  currentTarget.dispatchEvent(
    new window.MouseEvent("contextmenu", { bubbles: true, cancelable: true, button: 2, clientX: left, clientY: bottom + 4 }),
  );
}

function RowButton({
  icon,
  label,
  busy = false,
  onClick,
}: { icon: IconSvgElement; label: string; busy?: boolean; onClick: (event: MouseEvent<HTMLButtonElement>) => void }) {
  return (
    <button
      type="button"
      title={label}
      aria-label={label}
      disabled={busy}
      onClick={onClick}
      className="relative grid size-7 shrink-0 cursor-pointer place-items-center rounded-md text-muted-foreground transition-colors hover:bg-accent hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default"
    >
      {busy ? <Spinner className="size-3.5" /> : <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-4" />}
    </button>
  );
}
