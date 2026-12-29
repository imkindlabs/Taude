// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { LineCounts } from "@/components/line-counts";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Tooltip, TooltipContent } from "@/components/ui/tooltip";
import { useBrowserStore } from "@/features/browser";
import { triggerShortcut } from "@/features/settings";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { useT } from "@/i18n";
import { isLive, openPullDialog, usePullOf } from "@/features/github/pull-requests";
import { PullSign } from "@/features/github/pull-sign";
import { openLink } from "@/lib/open-link";
import { cn } from "@/lib/utils";
import { useAuiState } from "@assistant-ui/react";
import {
  Attachment01Icon,
  CheckListIcon,
  ComputerTerminal01Icon,
  GitCommitHorizontalIcon,
  Telescope02Icon,
  InternetIcon,
  McpServerIcon,
  MoreHorizontalIcon,
  PinIcon,
  PlusMinusSquare01Icon,
  PlusSignIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import { GitBranchIcon, GitPullRequestIcon } from "lucide-react";
import { Tooltip as TooltipPrimitive } from "radix-ui";
import { type ReactNode, useEffect, useRef, useState } from "react";
import { create } from "zustand";
import { type SummarySource, linkDomain, threadSources } from "../lib/chat-summary";
import { useChatProjects } from "../hooks/use-chat-projects";
import { useChatActive } from "../runtime-provider";
import { taskProgress } from "../lib/task-list";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { usePinnedAnswers } from "../hooks/use-pinned-answers";
import { useBookmarkedTurnsStore } from "../stores/bookmarked-turns-store";
import { useChatEdits } from "../stores/chat-edits-store";
import { mayOpenPull, pullRequestUrl } from "../lib/git-actions";
import { useResearchRunStore } from "../stores/research-run-store";
import { useFinishedSteps, useRunningActivityLine } from "./activity";
import { useFilesProjectId, useFilesProjectTurns } from "./chat-files-menu";
import { openChanges, useGitState } from "./git-common";
import { ProjectSection } from "./project-rows";
import { useTaskList } from "./task-list";
import { openAppsPage } from "@/features/connectors";

/** A pinned answer, by the words that asked for it. */
type Pinned = { id: string; asked: string };

const useSummaryStore = create<{ sources: SummarySource[]; hasMessages: boolean; pinned: Pinned[] }>(() => ({
  sources: [],
  hasMessages: false,
  pinned: [],
}));

export function chatHasMessages(): boolean {
  return useSummaryStore.getState().hasMessages;
}

export function useChatHasMessages(): boolean {
  return useSummaryStore((state) => state.hasMessages);
}

export function SummaryBridge() {
  const settled = useAuiState(({ thread }) => (thread.isRunning ? null : thread.messages));
  const hasMessages = useAuiState(({ thread }) => thread.messages.length > 0);
  const shown = useChatActive();
  const threadId = useAuiState(({ threadListItem }) => threadListItem.id);
  const sourcesOf = useRef<string | null>(null);
  useEffect(() => {
    if (!shown) {
      sourcesOf.current = null;
      useSummaryStore.setState({ sources: [], hasMessages: false });
    } else if (settled) {
      sourcesOf.current = threadId;
      useSummaryStore.setState({ sources: threadSources(settled) });
    } else if (sourcesOf.current !== threadId) {
      sourcesOf.current = threadId;
      useSummaryStore.setState({ sources: [] });
    }
  }, [settled, shown, threadId]);
  useEffect(() => {
    if (shown) useSummaryStore.setState({ hasMessages });
  }, [hasMessages, shown]);
  const remoteId = useAuiState(({ threadListItem }) => threadListItem.remoteId);
  usePinnedAnswers(remoteId);
  const marks = useBookmarkedTurnsStore((state) => (remoteId ? state.bookmarkedByThread[remoteId] : undefined));
  useEffect(() => {
    if (!shown || !settled) return;
    const pinned = !marks
      ? []
      : settled
          .filter((message) => marks.includes(message.id))
          .map(({ id, content }) => ({ id, asked: content.map((part) => (part.type === "text" ? part.text : "")).join(" ").trim() }));
    useSummaryStore.setState({ pinned });
  }, [marks, settled, shown]);
  useEffect(() => () => useSummaryStore.setState({ sources: [], hasMessages: false, pinned: [] }), []);
  return null;
}

export const SUMMARY_PREVIEW_ROWS = 5;

export const SUMMARY_ROW =
  "sidebar-nav-btn flex h-[calc(30px*var(--ui-space-scale,1))] w-full min-w-0 cursor-pointer items-center gap-[calc(8.5px*var(--ui-space-scale,1))] rounded-md pl-3 pr-3 text-start text-ui-14p5 leading-ui-19 tracking-nav font-medium focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring";
export const SUMMARY_ICON = "size-icon shrink-0";
const META = "max-w-[45%] shrink-0 truncate text-ui-13 font-normal tabular-nums text-nav-fg-muted";
const SECTION_STATE_KEY = "unsloth_chat_summary_sections";

function loadCollapsed(): Record<string, boolean> {
  try {
    const parsed = JSON.parse(window.localStorage.getItem(SECTION_STATE_KEY) ?? "{}");
    return parsed && typeof parsed === "object" ? parsed : {};
  } catch {
    return {};
  }
}

function AddButton({
  label,
  onClick,
  asTrigger = false,
}: {
  label: string;
  onClick?: () => void;
  asTrigger?: boolean;
}) {
  const button = (
    <button type="button" aria-label={label} onClick={onClick} className="sidebar-header-action">
      <HugeiconsIcon icon={PlusSignIcon} strokeWidth={1.75} className="size-icon" />
    </button>
  );
  return (
    <Tooltip>
      <TooltipPrimitive.Trigger asChild={true}>
        {asTrigger ? <DropdownMenuTrigger asChild={true}>{button}</DropdownMenuTrigger> : button}
      </TooltipPrimitive.Trigger>
      <TooltipContent side="bottom" sideOffset={6} className="tooltip-compact">
        {label}
      </TooltipContent>
    </Tooltip>
  );
}

export function SummarySection({
  id,
  label,
  add,
  empty,
  children,
}: {
  id: string;
  label: string;
  add?: ReactNode;
  empty?: string | null;
  children?: ReactNode;
}) {
  const t = useT();
  const [collapsed, setCollapsed] = useState(() => loadCollapsed()[id] === true);
  const toggle = () => {
    const next = !collapsed;
    setCollapsed(next);
    try {
      window.localStorage.setItem(SECTION_STATE_KEY, JSON.stringify({ ...loadCollapsed(), [id]: next }));
    } catch {
    }
  };
  return (
    <section
      data-summary-section={id}
      className="[&+&]:mt-[calc(10px*var(--ui-space-scale,1))] [&+&]:border-t [&+&]:border-[rgb(0_0_0_/_calc(0.08*var(--contrast-wash-gain,1)))] [&+&]:pt-[calc(10px*var(--ui-space-scale,1))] dark:[&+&]:border-[rgb(255_255_255_/_calc(0.08*var(--contrast-wash-gain,1)))]"
    >
      <div className="group/sidebar-header flex h-[calc(28px*var(--ui-space-scale,1))] items-center gap-1 pl-3 pr-[calc(5px*var(--ui-space-scale,1))] text-ui-14 leading-ui-17 font-medium text-[#80868b] dark:text-[#9aa0a6]">
        <button
          type="button"
          onClick={toggle}
          aria-expanded={!collapsed}
          aria-label={t(collapsed ? "chatFiles.summary.expand" : "chatFiles.summary.collapse", { label })}
          className="group/sb-collap flex min-w-0 flex-1 cursor-pointer items-center gap-1 rounded-sm focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
        >
          <span className="min-w-0 truncate">{label}</span>
          <HugeiconsIcon
            icon={ChevronDownStandardIcon}
            className={cn(
              "size-3.5 shrink-0 transition-[transform,opacity] duration-200",
              collapsed
                ? "-rotate-90 opacity-100"
                : "opacity-0 group-hover/sidebar-header:opacity-100 group-focus-visible/sb-collap:opacity-100",
            )}
          />
        </button>
        {add}
      </div>
      {collapsed ? null : empty ? (
        <p className="flex h-[calc(30px*var(--ui-space-scale,1))] items-center pl-3 pr-4 text-ui-13 leading-ui-18 tracking-nav text-nav-fg-muted">
          {empty}
        </p>
      ) : (
        <ul className="flex flex-col">{children}</ul>
      )}
    </section>
  );
}

export function SummaryRow({
  icon,
  label,
  meta,
  muted = false,
  wide = false,
  onClick,
  data,
}: {
  icon?: ReactNode;
  label: ReactNode;
  meta?: ReactNode;
  muted?: boolean;
  wide?: boolean;
  onClick?: () => void;
  data?: string;
}) {
  const body = (
    <>
      {icon}
      <span dir="auto" className="min-w-0 flex-1 truncate">
        {label}
      </span>
      {meta ? <span className={cn(META, wide && "max-w-[75%]")}>{meta}</span> : null}
    </>
  );
  return (
    <li>
      {onClick ? (
        <button
          type="button"
          onClick={onClick}
          data-summary-row={data}
          className={cn(SUMMARY_ROW, muted && "text-nav-fg-muted")}
        >
          {body}
        </button>
      ) : (
        <div data-summary-row={data} className={cn(SUMMARY_ROW, "cursor-default hover:!bg-transparent")}>
          {body}
        </div>
      )}
    </li>
  );
}

export const summaryGlyph = (icon: IconSvgElement) => (
  <HugeiconsIcon icon={icon} strokeWidth={1.75} className={SUMMARY_ICON} />
);

export function SummaryViewAll({ label, onClick }: { label: string; onClick: () => void }) {
  return (
    <SummaryRow
      muted={true}
      icon={summaryGlyph(MoreHorizontalIcon)}
      label={label}
      onClick={onClick}
      data="view-all"
    />
  );
}

export function afterClose(close: () => void, run: () => void) {
  close();
  window.setTimeout(run, 120);
}

function SourceThumb({ source }: { source: SummarySource }) {
  const [failed, setFailed] = useState(false);
  if (source.kind === "attachment" && source.image && !failed) {
    return (
      <img
        src={source.image}
        alt=""
        draggable={false}
        onError={() => setFailed(true)}
        className={cn(SUMMARY_ICON, "rounded-[4px] object-cover")}
      />
    );
  }
  return summaryGlyph(source.kind === "link" ? InternetIcon : Attachment01Icon);
}

function SourcesSection({ onJump, onClose }: { onJump: (messageId: string) => void; onClose: () => void }) {
  const t = useT();
  const sources = useSummaryStore((state) => state.sources);
  const [expanded, setExpanded] = useState(false);
  const attach = () => afterClose(onClose, () => triggerShortcut("attachFiles"));
  const connect = () => afterClose(onClose, () => openAppsPage());
  const more = sources.length > SUMMARY_PREVIEW_ROWS;
  return (
    <SummarySection
      id="sources"
      label={t("chatFiles.summary.sources")}
      empty={sources.length === 0 ? t("chatFiles.summary.noSources") : null}
      add={
        <DropdownMenu>
          <AddButton label={t("chatFiles.summary.addSource")} asTrigger={true} />
          <DropdownMenuContent
            align="end"
            sideOffset={4}
            className="unsloth-plus-menu sidebar-row-menu sidebar-menu w-52"
          >
            <DropdownMenuItem onSelect={attach}>
              <HugeiconsIcon icon={Attachment01Icon} strokeWidth={1.75} />
              {t("chatFiles.summary.attachFiles")}
            </DropdownMenuItem>
            <DropdownMenuItem onSelect={connect}>
              <HugeiconsIcon icon={McpServerIcon} strokeWidth={1.75} />
              {t("chatFiles.summary.connectApps")}
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
      }
    >
      {(expanded ? sources : sources.slice(0, SUMMARY_PREVIEW_ROWS)).map((source) => (
        <SummaryRow
          key={source.id}
          data={source.id}
          icon={<SourceThumb source={source} />}
          label={source.kind === "link" ? source.title || linkDomain(source.url) : source.name}
          meta={source.kind === "link" && source.title ? linkDomain(source.url) : undefined}
          onClick={() =>
            source.kind === "link" ? openLink(source.url) : onJump(source.messageId)
          }
        />
      ))}
      {more ? (
        <SummaryViewAll
          label={
            expanded
              ? t("chatFiles.summary.showLess")
              : t("chatFiles.summary.viewAll", { count: sources.length })
          }
          onClick={() => setExpanded((value) => !value)}
        />
      ) : null}
    </SummarySection>
  );
}

function PinnedSection({ onJump }: { onJump: (messageId: string) => void }) {
  const t = useT();
  const pinned = useSummaryStore((state) => state.pinned);
  if (pinned.length === 0) return null;
  return (
    <SummarySection id="pinned" label={t("library.chats.badges.pinned")}>
      {pinned.map(({ id, asked }) => (
        <SummaryRow
          key={id}
          data="pinned"
          icon={summaryGlyph(PinIcon)}
          label={asked || t("rewind.attachmentOnly")}
          onClick={() => onJump(id)}
        />
      ))}
    </SummarySection>
  );
}

function ActivitySection({ onClose }: { onClose: () => void }) {
  const t = useT();
  const plan = useTaskList();
  const running = useRunningActivityLine();
  const edits = useChatEdits();
  const { finished, failed } = useFinishedSteps();
  const research = useLatestResearch();
  if (!plan && !running && !research && !finished && edits.length === 0)
    return null;
  const progress = plan ? taskProgress(plan) : null;
  const open = () => afterClose(onClose, () => useBrowserStore.getState().openSurface({ surface: "activity" }));
  return (
    <SummarySection id="activity" label={t("chatFiles.summary.activity")}>
      {progress ? (
        <SummaryRow
          data="plan"
          icon={summaryGlyph(CheckListIcon)}
          label={t("browser.surfaces.plan")}
          meta={t("browser.surfaces.tasksProgress", { done: progress.done, total: progress.total })}
          onClick={open}
        />
      ) : null}
      {running ? (
        <SummaryRow
          data="running"
          icon={summaryGlyph(ComputerTerminal01Icon)}
          label={t("browser.surfaces.activityRunning")}
          meta={running}
          onClick={open}
        />
      ) : null}
      {finished > 0 ? (
        <SummaryRow
          data="finished"
          wide={true}
          icon={summaryGlyph(ComputerTerminal01Icon)}
          label={t("browser.surfaces.activity")}
          meta={
            <>
              {t("browser.surfaces.activityFinished", { count: finished })}
              {failed ? (
                <span className="text-destructive">
                  {" · "}
                  {t("browser.surfaces.activityFailed", { count: failed })}
                </span>
              ) : null}
            </>
          }
          onClick={open}
        />
      ) : null}
      {research ? (
        <SummaryRow
          data="research"
          icon={summaryGlyph(Telescope02Icon)}
          label={research.title ?? t("browser.surfaces.research")}
          onClick={() =>
            afterClose(onClose, () =>
              useBrowserStore
                .getState()
                .openSurface({ surface: "research", runId: research.runId }),
            )
          }
        />
      ) : null}
      {edits.length > 0 ? (
        <SummaryRow
          data="edits"
          icon={summaryGlyph(PlusMinusSquare01Icon)}
          label={t("browser.file.changes")}
          meta={
            <LineCounts
              added={edits.reduce((sum, file) => sum + file.added, 0)}
              removed={edits.reduce((sum, file) => sum + file.removed, 0)}
            />
          }
          onClick={() =>
            afterClose(onClose, () =>
              useBrowserStore.getState().openSurface({ surface: "edits" }),
            )
          }
        />
      ) : null}
    </SummarySection>
  );
}

function useLatestResearch(): { runId: string; title?: string } | null {
  const threadId = useChatRuntimeStore((state) => state.activeThreadId);
  const runId = useResearchRunStore((state) =>
    threadId ? state.latestRunByThreadId[threadId] : undefined,
  );
  const title = useResearchRunStore((state) =>
    runId ? state.sessions[runId]?.run.plan?.title : undefined,
  );
  return runId ? { runId, title } : null;
}

function GitSection({ onClose }: { onClose: () => void }) {
  const t = useT();
  const projectId = useFilesProjectId();
  const turns = useFilesProjectTurns();
  const { projects } = useChatProjects();
  const known = projects.find(({ id }) => id === projectId)?.workingFolderBranch;
  const { state } = useGitState(known ? projectId : null, String(turns));
  const threadId = useChatRuntimeStore((store) => store.activeThreadId);
  const pull = usePullOf(threadId);
  const branch = state?.branch ?? known;
  if (!branch) return null;
  const counts = [
    state?.ahead ? `↑${state.ahead}` : null,
    state?.incoming || state?.behind ? `↓${state.incoming || state.behind}` : null,
  ];
  const meta = [state?.worktree ? t("chatFiles.summary.worktree") : null, ...counts]
    .filter(Boolean)
    .join(" ");
  const show = (scope: "uncommitted" | "history") => () =>
    afterClose(onClose, () => openChanges(scope));
  return (
    <SummarySection id="git" label="Git">
      <SummaryRow
        data="branch"
        icon={
          <GitBranchIcon aria-hidden="true" strokeWidth={1.75} className={SUMMARY_ICON} />
        }
        label={branch}
        meta={meta}
        onClick={show("uncommitted")}
      />
      {state?.changed ? (
        <SummaryRow
          data="uncommitted"
          icon={summaryGlyph(PlusMinusSquare01Icon)}
          label={t("chatExtras.edits.uncommitted")}
          meta={state.changed}
          onClick={show("uncommitted")}
        />
      ) : null}
      {state?.last ? (
        <SummaryRow
          data="last-commit"
          icon={summaryGlyph(GitCommitHorizontalIcon)}
          label={state.last.subject}
          onClick={show("history")}
        />
      ) : null}
      {pull && projectId ? (
        <SummaryRow
          data="pull-request"
          icon={<PullSign pull={pull} className={SUMMARY_ICON} />}
          label={pull.title}
          meta={`#${pull.number}`}
          onClick={() => afterClose(onClose, () => openPullDialog({ projectId, threadId }))}
        />
      ) : null}
      {state && projectId && mayOpenPull(state) && !(pull && (isLive(pull) || pull.sha === state.head)) ? (
        <SummaryRow
          data="new-pull-request"
          icon={<GitPullRequestIcon aria-hidden="true" strokeWidth={1.75} className={SUMMARY_ICON} />}
          label={t("chatExtras.git.createPullRequest")}
          onClick={() => afterClose(onClose, () => openPullDialog({ projectId, threadId, page: pullRequestUrl(state) }))}
        />
      ) : null}
    </SummarySection>
  );
}


/** What it is doing, what it changed, and what it used. The folder, the model and the tools have places of their own. */
export function ChatSummaryPage({
  outputs,
  onJump,
  onClose,
}: {
  outputs: ReactNode;
  onJump: (messageId: string) => void;
  onClose: () => void;
}) {
  const t = useT();
  const create = () => afterClose(onClose, () => triggerShortcut("openComposerMenu"));
  return (
    <div data-chat-summary="">
      <PinnedSection onJump={onJump} />
      <ActivitySection onClose={onClose} />
      <GitSection onClose={onClose} />
      <ProjectSection onClose={onClose} />
      <SummarySection
        id="outputs"
        label={t("chatFiles.summary.outputs")}
        empty={outputs ? null : t("chatFiles.summary.noOutputs")}
        add={<AddButton label={t("chatFiles.summary.createOutput")} onClick={create} />}
      >
        {outputs}
      </SummarySection>
      <SourcesSection onJump={onJump} onClose={onClose} />
    </div>
  );
}
