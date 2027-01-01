// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import {
  BookOpen01Icon,
  BrowserIcon,
  CheckListIcon,
  FolderLibraryIcon,
  GameController01Icon,
  Image01Icon,
  NoteEditIcon,
  PlusMinusSquare01Icon,
  Search01Icon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { type ReactNode, useEffect, useState } from "react";
import { Spinner } from "@/components/ui/spinner";
import { useBrowserStore } from "@/features/browser";
import { listProjectDocuments, subscribeProjectSourcesUpdated } from "@/features/rag/api/rag-api";
import { useLocale, useT } from "@/i18n";
import { listProjectFiles } from "../api/chat-api";
import { useChatArtifactsStore } from "../artifacts/store";
import { timeAgo } from "../lib/time-ago";
import type { RowStatus } from "../lib/sidebar-list";
import { useAskingThreads } from "../stores/elsewhere-runs-store";
import { openProjectInstructions } from "../stores/project-settings-dialog-store";
import { useChatNavigationStore } from "../stores/chat-navigation-store";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import type { ProjectRecord } from "../types";
import { ApprovalMark } from "./approval-mark";
import { openChanges, useGitState } from "./git-common";

function Fact({ icon, title, onClick, children }: { icon: IconSvgElement; title: string; onClick: () => void; children: ReactNode }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="flex min-w-[calc(150px*var(--ui-space-scale,1))] flex-1 cursor-pointer flex-col gap-1 rounded-lg border border-border px-3 py-2.5 text-start transition-colors hover:bg-wash-5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      <span className="flex items-center gap-2 font-medium text-ui-13">
        <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-4 shrink-0 text-muted-foreground" />
        {title}
      </span>
      <span className="w-full truncate text-muted-foreground text-ui-12">{children}</span>
    </button>
  );
}

function useSourceCount(projectId: string): number | null {
  const [count, setCount] = useState<number | null>(null);
  useEffect(() => {
    let gone = false;
    const read = () =>
      void listProjectDocuments(projectId).then(
        (found) => !gone && setCount(found.filter((one) => one.status !== "failed").length),
        () => undefined,
      );
    read();
    const stop = subscribeProjectSourcesUpdated(projectId, read);
    return () => {
      gone = true;
      stop();
    };
  }, [projectId]);
  return count;
}

/** What one wants to know before typing: what is not committed, what the model is told, what it can look up. */
export function ProjectFacts({ project, onSources }: { project: ProjectRecord; onSources: () => void }) {
  const t = useT();
  const running = useChatRuntimeStore((state) => Object.values(state.runningByThreadId).filter(Boolean).length);
  const { state: git } = useGitState(project.workingFolderBranch ? project.id : null, String(running));
  const sources = useSourceCount(project.id);
  const told = project.instructions?.trim().split("\n", 1)[0];
  return (
    <div className="mt-6 flex flex-wrap gap-2">
      {git ? (
        <Fact icon={PlusMinusSquare01Icon} title={t("browser.file.changes")} onClick={() => openChanges("uncommitted")}>
          {git.changed === 0
            ? t("chatPage.project.noChanges")
            : git.changed === 1
              ? t("chatPage.project.changedOne")
              : t("chatPage.project.changedMany", { count: git.changed })}
        </Fact>
      ) : null}
      <Fact icon={NoteEditIcon} title={t("projectDialog.edit.instructions")} onClick={() => openProjectInstructions(project.id)}>
        {told || t("chatPage.project.instructionsNone")}
      </Fact>
      {git ? null : (
        <Fact icon={FolderLibraryIcon} title={t("browser.surfaces.files")} onClick={() => useBrowserStore.getState().openSurface({ surface: "files" })}>
          {t("chatPage.project.filesAbout")}
        </Fact>
      )}
      <Fact icon={BookOpen01Icon} title={t("chatPage.project.sources")} onClick={onSources}>
        {!sources
          ? t("chatPage.project.sourcesNone")
          : sources === 1
            ? t("chatPage.project.sourcesOne")
            : t("chatPage.project.sourcesMany", { count: sources })}
      </Fact>
    </div>
  );
}

const STARTERS = [
  [BookOpen01Icon, "starterExplain"],
  [Search01Icon, "starterBugs"],
  [CheckListIcon, "starterTests"],
] as const;

/** An empty folder has nothing to explain or fix, only something to begin. */
const FIRST_STEPS = [
  [BrowserIcon, "starterSite"],
  [GameController01Icon, "starterGame"],
  [Image01Icon, "starterPhotos"],
] as const;

/** For a folder nobody has worked in yet. A press only writes the words into the message box. */
export function FolderStarters({ projectId }: { projectId: string }) {
  const t = useT();
  const [empty, setEmpty] = useState<boolean | null>(null);
  useEffect(() => {
    const stop = new AbortController();
    listProjectFiles(projectId, "", false, stop.signal).then(
      (listing) => setEmpty(listing.entries.length === 0),
      () => {
        if (!stop.signal.aborted) setEmpty(false);
      },
    );
    return () => stop.abort();
  }, [projectId]);
  if (empty === null) return null;
  return (
    <ul className="mt-6 flex flex-col">
      {(empty ? FIRST_STEPS : STARTERS).map(([icon, key]) => (
        <li key={key}>
          <button
            type="button"
            onClick={() => useChatArtifactsStore.getState().stageFixPrompt(t(`chatPage.project.${key}`))}
            className="flex w-full cursor-pointer items-center gap-3 rounded-md px-3 py-2.5 text-start text-ui-14 text-muted-foreground transition-colors hover:bg-wash-5 hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
          >
            <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-4 shrink-0" />
            {t(`chatPage.project.${key}`)}
          </button>
        </li>
      ))}
    </ul>
  );
}

/** What a chat is doing, for the home's list: the same order of weight as in the sidebar. */
export function useHomeStatus(): (ids: readonly string[]) => RowStatus {
  const running = useChatRuntimeStore((state) => state.runningByThreadId);
  const asked = useAskingThreads();
  const unread = useChatNavigationStore((state) => state.unreadThreadIds);
  return (ids) => {
    const works = ids.some((id) => running[id]);
    if (works && ids.some((id) => asked.has(id))) return "asking";
    return works ? "working" : ids.some((id) => unread.has(id)) ? "news" : "idle";
  };
}

export function HomeStatus({ status, at }: { status: RowStatus; at: number }) {
  const t = useT();
  const locale = useLocale();
  if (status === "idle") return <>{timeAgo(locale, at) || t("shell.rowStatus.justNow")}</>;
  return (
    <span className="inline-flex items-center gap-1.5">
      {status === "asking" ? (
        <ApprovalMark className="size-3.5" />
      ) : status === "working" ? (
        <Spinner aria-hidden="true" className="size-3.5" />
      ) : (
        <span aria-hidden="true" className="size-2 rounded-full bg-switched-on" />
      )}
      {t(`shell.rowStatus.${status}`)}
    </span>
  );
}
