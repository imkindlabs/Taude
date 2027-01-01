// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Tooltip, TooltipContent } from "@/components/ui/tooltip";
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
  GitCommitHorizontalIcon,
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
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { usePinnedAnswers } from "../hooks/use-pinned-answers";
import { useBookmarkedTurnsStore } from "../stores/bookmarked-turns-store";
import { mayOpenPull, pullRequestUrl } from "../lib/git-actions";
import { useFilesProjectId, useFilesProjectTurns } from "./chat-files-menu";
import { openChanges, useGitState } from "./git-common";
import { ProjectSection } from "./project-rows";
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
  "sidebar-nav-btn flex h-[calc(30px*var(--ui-space-scale,1))] w-full min-w-0 cursor-pointer items-center gap-[calc(8.5px*var(--ui-space-scale,1))] rounded-sm pl-3 pr-3 text-start text-ui-13 leading-ui-18 tracking-nav focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring";
export const SUMMARY_ICON = "size-icon shrink-0";
const META = "max-w-[45%] shrink-0 truncate text-ui-12 tabular-nums text-nav-fg-muted";
/** A hairline and some air between one section and the next. */
export const SUMMARY_DIVIDED =
  "[&+&]:mt-[calc(10px*var(--ui-space-scale,1))] [&+&]:border-t [&+&]:border-[rgb(0_0_0_/_calc(0.08*var(--contrast-wash-gain,1)))] [&+&]:pt-[calc(10px*var(--ui-space-scale,1))] dark:[&+&]:border-[rgb(255_255_255_/_calc(0.08*var(--contrast-wash-gain,1)))]";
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

/** A heading that folds what stands under it. Nothing is mounted while it is folded. */
export function FoldingSection({
  id,
  label,
  meta,
  add,
  open,
  onToggle,
  children,
}: {
  id: string;
  label: string;
  meta?: ReactNode;
  add?: ReactNode;
  open: boolean;
  onToggle: () => void;
  children: ReactNode;
}) {
  const t = useT();
  return (
    <section data-summary-section={id} className={SUMMARY_DIVIDED}>
      <div className="flex h-[calc(28px*var(--ui-space-scale,1))] items-center gap-1 pl-3 pr-[calc(5px*var(--ui-space-scale,1))] text-ui-12 leading-ui-17 font-medium text-[#80868b] dark:text-[#9aa0a6]">
        <button
          type="button"
          onClick={onToggle}
          aria-expanded={open}
          aria-label={t(open ? "chatFiles.summary.collapse" : "chatFiles.summary.expand", { label })}
          className="flex min-w-0 flex-1 cursor-pointer items-center gap-1.5 rounded-sm focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
        >
          <span className="min-w-0 truncate">{label}</span>
          {meta ? <span className="shrink-0 font-normal tabular-nums">{meta}</span> : null}
          <HugeiconsIcon
            icon={ChevronDownStandardIcon}
            className={cn(
              "size-3.5 shrink-0 transition-transform duration-200",
              !open && "-rotate-90 rtl:rotate-90",
            )}
          />
        </button>
        {add}
      </div>
      {open ? children : null}
    </section>
  );
}

export function SummarySection({
  id,
  label,
  meta,
  add,
  empty,
  children,
}: {
  id: string;
  label: string;
  meta?: ReactNode;
  add?: ReactNode;
  empty?: string | null;
  children?: ReactNode;
}) {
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
    <FoldingSection id={id} label={label} meta={meta} add={add} open={!collapsed} onToggle={toggle}>
      {empty ? (
        <p className="flex h-[calc(30px*var(--ui-space-scale,1))] items-center pl-3 pr-4 text-ui-13 leading-ui-18 tracking-nav text-nav-fg-muted">
          {empty}
        </p>
      ) : (
        <ul className="flex flex-col">{children}</ul>
      )}
    </FoldingSection>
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

/** What belongs to the chat as a whole. What the model is doing stands in front of it, see ActivitySteps. */
export function ChatSummaryPage({
  outputs,
  onJump,
  onClose,
}: {
  /** Left out where the files have their own place on the first page. */
  outputs?: ReactNode;
  onJump: (messageId: string) => void;
  onClose: () => void;
}) {
  const t = useT();
  const create = () => afterClose(onClose, () => triggerShortcut("openComposerMenu"));
  return (
    <div data-chat-summary="">
      <PinnedSection onJump={onJump} />
      <GitSection onClose={onClose} />
      <ProjectSection onClose={onClose} />
      {outputs === undefined ? null : (
        <SummarySection
          id="outputs"
          label={t("chatFiles.summary.outputs")}
          empty={outputs ? null : t("chatFiles.summary.noOutputs")}
          add={<AddButton label={t("chatFiles.summary.createOutput")} onClick={create} />}
        >
          {outputs}
        </SummarySection>
      )}
      <SourcesSection onJump={onJump} onClose={onClose} />
    </div>
  );
}
