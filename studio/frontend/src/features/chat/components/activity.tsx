// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { findChatOutputTarget } from "@/components/assistant-ui/chat-output-target";
import { engineFindsSkippedContent } from "@/components/assistant-ui/math-block-containment";
import { requestJumpToMessage } from "@/components/assistant-ui/message-jump";
import { CodeSourceView } from "@/components/code-source-view";
import { DiffView } from "@/components/diff-view";
import { LineCounts } from "@/components/line-counts";
import { waitsForPerson } from "@/components/assistant-ui/tool-fold-exemptions";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { useBrowserStore } from "@/features/browser";
import { githubCallLabel } from "@/features/github/call-label";
import { KIND_ICONS as FILE_ICONS } from "@/features/library";
import { Folder01Icon } from "@/lib/folder-icons";
import { type TranslationKey, useLocale, useT } from "@/i18n";
import { CursorInWindowIcon } from "@/lib/browser-use-icon";
import {
  ChevronDownStandardIcon,
  ChevronRightStandardIcon,
} from "@/lib/chevron-icons";
import { lasted } from "@/lib/lasted";
import { stripAnsi, tailToolOutput } from "@/lib/strip-ansi";
import { titleWhenCut } from "@/lib/title-when-cut";
import { cn } from "@/lib/utils";
import { visibleInterval } from "@/lib/visible-interval";
import { useAui, useAuiState } from "@assistant-ui/react";
import {
  Alert02Icon,
  Brain03Icon,
  CheckmarkCircle02Icon,
  Clock01Icon,
  CodeIcon,
  ComputerTerminal01Icon,
  Edit03Icon,
  HelpCircleIcon,
  InternetIcon,
  LibrariesIcon,
  Scroll01Icon,
  Search01Icon,
  StopCircleIcon,
  Telescope02Icon,
  ViewIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon, type IconSvgElement } from "@hugeicons/react";
import {
  createContext,
  memo,
  startTransition,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from "react";
import { create } from "zustand";
import {
  type ActivityGroup,
  type ActivityKind,
  type ActivityState,
  type ActivityTranslate,
  type ToolActivity,
  type ToolDetail,
  answerState,
  chatToolActivity,
  clip,
  chunkFromOldest,
  describeActivity,
  describeGroup,
  groupActivity,
  ranAndFailed,
  researchState,
  sameGroups,
  stepClock,
  stepsOfAnswer,
  toolDetail,
  withoutResearchCall,
} from "../lib/activity";
import { stableList } from "../lib/stable-list";
import { useChatActive } from "../runtime-provider";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { useResearchRunStore } from "../stores/research-run-store";
import { toolOutputKey, useToolPaneScope, useUnresolvedToolPaneScope } from "../tool-output-scope";
import { APPROVAL_SETTLE_MS } from "../utils/approval-waiting";
import { incompleteNoticeKey, readIncompleteInfo } from "../utils/continuation";
import { priorPassTiming } from "../utils/continued-timing";
import { ApprovalMark } from "./approval-mark";
import { FoldingSection, SummarySection } from "./chat-summary";
import { useSideChatRunning } from "./side-chat";
import { PlanSection, useAnswerTaskList, useTaskListRunning } from "./task-list";

type Item = Pick<
  ToolActivity,
  "id" | "kind" | "subject" | "path" | "action" | "files" | "delta" | "state"
> & {
  messageId?: string;
  tool?: string;
  text?: string;
  open: () => void;
  detail?: () => ToolDetail | null;
};

/** The chat's last answer. The column stands outside the chat's own provider, so it is told here. */
type Answer = {
  id: string | null;
  state: ActivityState;
  seconds: number;
  notice?: TranslationKey;
  error?: string;
};

const NONE: ReadonlySet<string> = new Set();
const useToolActivityStore = create<{
  items: ToolActivity[];
  answer: Answer | null;
  /** The steps that stand still until the person answers. */
  waiting: ReadonlySet<string>;
}>(() => ({ items: [], answer: null, waiting: NONE }));

/** What closes before a row leads somewhere else: the popup does, the column stays. */
export const LeaveContext = createContext<() => void>(() => undefined);

// Not in the rows: a finished step moves to another list and remounts.
const useOpenStore = create<{ open: Record<string, boolean> }>(() => ({
  open: {},
}));
const setOpen = (id: string, open: boolean) =>
  useOpenStore.setState((state) => ({ open: { ...state.open, [id]: open } }));
const useAnyOpen = (items: readonly { id: string }[]) =>
  useOpenStore((state) => items.some(({ id }) => state.open[id]));

export function useStepsWaiting(): boolean {
  return useToolActivityStore((state) => state.waiting.size > 0);
}

export function useToolsRunning(): boolean {
  return useToolActivityStore((state) =>
    state.items.some((item) => item.state === "running"),
  );
}

function useActivityTranslate(): ActivityTranslate {
  const t = useT();
  return useCallback(
    (key, values) => t(`chatExtras.activity.${key}` as TranslationKey, values),
    [t],
  );
}

export function useHasToolActivity(): boolean {
  return useToolActivityStore((state) => state.items.length > 0);
}

type Translate = ReturnType<typeof useT>;

/** What a GitHub call does, in the language shown now. */
const inWords = <T extends Pick<ToolActivity, "subject" | "github">>(item: T, t: Translate): T =>
  item.github ? { ...item, subject: clip(githubCallLabel(item.github, t)) } : item;

let readPart: (messageId: string, part: number) => unknown = () => null;
let readLive: (callId: string) => string = () => "";

const clock = stepClock();

type EndedMessage = Parameters<typeof answerState>[0] & { metadata?: unknown };

function endedAnswer(id: string | null, message: EndedMessage): Answer {
  const state = answerState(message, false);
  const timing = priorPassTiming(message.metadata);
  const reason = readIncompleteInfo(message.metadata)?.reason;
  const noted = (message.metadata as { custom?: { generationError?: unknown } } | undefined)?.custom?.generationError;
  const error = String((message.status as { error?: unknown } | undefined)?.error ?? "") || noted;
  return {
    id,
    state,
    seconds: Math.round((timing?.durationMs ?? timing?.totalStreamTime ?? 0) / 1000),
    ...(reason && reason !== "cancelled"
      ? { notice: incompleteNoticeKey(reason) }
      : state === "failed" && typeof error === "string" && error
        ? { error }
        : {}),
  };
}

export function ActivityBridge() {
  const aui = useAui();
  const [stable] = useState(() => stableList<ToolActivity>());
  const calls = useAuiState(({ thread }) => {
    const live = thread.isRunning ? thread.messages.at(-1) : undefined;
    return stable(chatToolActivity(thread.messages, live));
  });
  const running = useAuiState(({ thread }) => thread.isRunning);
  const answerId = useAuiState(({ thread }) => {
    const last = thread.messages.at(-1);
    return last?.role === "assistant" ? last.id : null;
  });
  const ended = useAuiState(({ thread }) => {
    const last = thread.messages.at(-1);
    return thread.isRunning || last?.role !== "assistant" ? null : last;
  });
  const confirmations = useChatRuntimeStore((state) => state.toolConfirmations);
  // Compare keeps this runtime mounted, hidden.
  const shown = useChatActive();
  const asking = !shown
    ? ""
    : calls
        .filter(
          ({ state, tool, callId }) =>
            state === "running" &&
            waitsForPerson({ type: "tool-call", toolName: tool, toolCallId: callId }, confirmations),
        )
        .map(({ id }) => id)
        .join("\n");
  useEffect(() => {
    const items = shown ? [...calls] : [];
    clock.follow(items, new Set(asking.split("\n")), Date.now());
    useToolActivityStore.setState({ items });
  }, [calls, shown, asking]);
  useEffect(() => {
    // A call that is always allowed asks as well, for a moment.
    const timer = window.setTimeout(
      () => useToolActivityStore.setState({ waiting: asking ? new Set(asking.split("\n")) : NONE }),
      asking ? APPROVAL_SETTLE_MS : 0,
    );
    return () => window.clearTimeout(timer);
  }, [asking]);
  useEffect(() => {
    let answer: Answer | null = null;
    if (shown && running) answer = { id: answerId, state: "running", seconds: 0 };
    else if (shown && ended) answer = endedAnswer(answerId, ended);
    useToolActivityStore.setState({ answer });
  }, [shown, running, answerId, ended]);
  const scope = useToolPaneScope();
  const unresolved = useUnresolvedToolPaneScope();
  useEffect(() => {
    if (!shown) return;
    const read = (messageId: string, part: number) =>
      aui
        .thread()
        .getState()
        .messages.find((message) => message.id === messageId)?.content[part];
    readPart = read;
    readLive = (callId) => {
      const { toolLiveOutput } = useChatRuntimeStore.getState();
      return toolLiveOutput[toolOutputKey(scope, callId)] ?? toolLiveOutput[toolOutputKey(unresolved, callId)] ?? "";
    };
    return () => {
      if (readPart === read) readPart = () => null;
    };
  }, [aui, shown, scope, unresolved]);
  useEffect(() => () => useToolActivityStore.setState({ items: [], answer: null, waiting: NONE }), []);
  return null;
}

const KIND_ICONS: Partial<Record<ActivityKind, IconSvgElement>> = {
  search: InternetIcon,
  read: InternetIcon,
  browse: InternetIcon,
  browser: CursorInWindowIcon,
  edit: Edit03Icon,
  create: FILE_ICONS.document,
  python: CodeIcon,
  terminal: ComputerTerminal01Icon,
  console: ComputerTerminal01Icon,
  image: FILE_ICONS.image,
  video: FILE_ICONS.video,
  canvas: FILE_ICONS.web,
  look: ViewIcon,
  file: FILE_ICONS.document,
  find: Search01Icon,
  list: Folder01Icon,
  docs: LibrariesIcon,
  research: Telescope02Icon,
  skill: Scroll01Icon,
  remember: Brain03Icon,
  forget: Brain03Icon,
  ask: HelpCircleIcon,
  background: Clock01Icon,
};

function StateIcon({ item }: { item: Pick<Item, "kind" | "state"> }) {
  // A screen reader is told by Now what matters, not that something loads.
  if (item.state === "running")
    return (
      <span aria-hidden="true" className="shrink-0 text-switched-on">
        <Spinner />
      </span>
    );
  let icon = KIND_ICONS[item.kind] ?? CheckmarkCircle02Icon;
  if (item.state === "failed") icon = Alert02Icon;
  else if (item.state === "stopped") icon = StopCircleIcon;
  return (
    <HugeiconsIcon
      icon={icon}
      strokeWidth={1.75}
      className={cn(
        "size-4 shrink-0",
        item.state === "failed" ? "text-destructive" : "text-muted-foreground",
      )}
    />
  );
}

const LINE =
  "flex min-h-[calc(30px*var(--ui-space-scale,1))] w-full min-w-0 items-center gap-2 px-3 text-start text-ui-13 leading-ui-18";
const ROW = cn(
  LINE,
  "cursor-pointer rounded-sm transition-colors hover:bg-nav-surface-hover focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-inset focus-visible:ring-ring",
);

function Time({ seconds }: { seconds: number }) {
  const t = useT();
  return seconds < 1 ? null : (
    <span className="shrink-0 text-ui-12 tabular-nums text-muted-foreground">{lasted(seconds, t)}</span>
  );
}

function Elapsed({ id }: { id: string }) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => visibleInterval(() => setNow(Date.now()), 1000), []);
  return <Time seconds={clock.runs(id, now)} />;
}

function Failed() {
  const t = useT();
  return <span className="shrink-0 text-ui-12 text-destructive">{t("browser.surfaces.workFailed")}</span>;
}

/** What stands at the end of a step's line: one thing, the one that says most. */
function RowEnd({ item }: { item: Item }) {
  if (item.state === "running") return <Elapsed id={item.id} />;
  if (ranAndFailed(item)) return <Failed />;
  if (item.state === "done" && item.delta?.some(Boolean))
    return <LineCounts added={item.delta[0]} removed={item.delta[1]} />;
  return <Time seconds={clock.took(item.id)} />;
}

const DETAIL_REFRESH_MS = 1000;
const DETAIL_BOX = "max-h-[calc(200px*var(--ui-space-scale,1))] overflow-auto rounded-sm bg-muted/50";
const DETAIL_LABEL = "text-ui-12 text-muted-foreground";

function Detail({ item, onShow }: { item: Item; onShow: () => void }) {
  const t = useT();
  const [detail, setDetail] = useState(() => item.detail?.() ?? null);
  const running = item.state === "running";
  useEffect(() => {
    const read = () => setDetail(item.detail?.() ?? null);
    read();
    return item.state === "running" ? visibleInterval(read, DETAIL_REFRESH_MS) : undefined;
  }, [item]);
  const input = detail?.input;
  const output = detail?.output ?? "";
  const receipt =
    (item.kind === "edit" || item.kind === "create") &&
    item.state === "done" &&
    /^@@ /m.test(output);
  return (
    <div data-activity-detail="" className="flex flex-col gap-1 ps-9 pe-3 pt-0.5 pb-2">
      {receipt ? (
        <div dir="ltr" className={DETAIL_BOX}>
          <DiffView diff={output} name={item.subject} wrap={true} className="py-0" />
        </div>
      ) : (
        <>
          {input ? (
            <>
              <span className={DETAIL_LABEL}>{t("browser.surfaces.workInput")}</span>
              <div dir="ltr" className={cn(DETAIL_BOX, "px-2.5 py-1.5")}>
                <CodeSourceView
                  code={input.text}
                  language={input.language}
                  className="h-auto overflow-visible [&_[data-streamdown=code-block-header]]:hidden [&_code>span]:before:!hidden [&_pre]:!whitespace-pre-wrap [&_pre]:[overflow-wrap:anywhere]"
                />
              </div>
            </>
          ) : null}
          <span className={DETAIL_LABEL}>
            {t(
              output
                ? "browser.surfaces.workOutput"
                : running
                  ? "browser.surfaces.workNoOutputYet"
                  : "browser.surfaces.workNoOutput",
            )}
          </span>
          {output ? (
            // Turned round, the box stays at its end while lines come in, unless somebody scrolls up.
            <div dir="ltr" className={cn(DETAIL_BOX, running && "flex flex-col-reverse")}>
              <pre className="px-2.5 py-1.5 font-mono text-xs leading-ui-18 whitespace-pre-wrap [overflow-wrap:anywhere] text-foreground/80 select-text">
                {output}
              </pre>
            </div>
          ) : null}
        </>
      )}
      <button
        type="button"
        onClick={onShow}
        className="w-fit cursor-pointer rounded-sm text-ui-12 text-muted-foreground underline-offset-2 transition-colors hover:text-foreground hover:underline focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
      >
        {t("chatExtras.edits.showInChat")}
      </button>
    </div>
  );
}

const Row = memo(function Row({ item, tr }: { item: Item; tr: ActivityTranslate }) {
  const t = useT();
  const leave = useContext(LeaveContext);
  const open = useOpenStore((state) => state.open[item.id] ?? false);
  const waiting = useToolActivityStore((state) => state.waiting.has(item.id));
  const show = () => {
    leave();
    item.open();
  };
  // The changed lines and the word "Failed" have the end of the line to themselves.
  const said = { ...item, delta: undefined, state: ranAndFailed(item) ? ("done" as const) : item.state };
  const text = item.text ?? describeActivity(said, tr);
  if (waiting)
    return (
      <li data-activity-row="waiting" className={cn(LINE, "py-1.5")}>
        <ApprovalMark className="size-4" />
        <span className="min-w-0 flex-1">
          <span className="block truncate">{t(waitingKey(item))}</span>
          <span dir="auto" className="block truncate text-muted-foreground">
            {item.subject || text}
          </span>
        </span>
        <Button type="button" size="xs" variant="secondary" className="shrink-0" onClick={show}>
          {t("browser.surfaces.workReview")}
        </Button>
      </li>
    );
  const expandable = Boolean(item.detail);
  return (
    <li className="flex flex-col" data-activity-row={item.state}>
      <button
        type="button"
        aria-expanded={expandable ? open : undefined}
        onClick={expandable ? () => setOpen(item.id, !open) : show}
        onMouseEnter={titleWhenCut(text)}
        className={ROW}
      >
        <StateIcon item={item} />
        <span
          dir="auto"
          className={cn("min-w-0 flex-1 truncate", item.state === "stopped" && "text-muted-foreground")}
        >
          {text}
        </span>
        <RowEnd item={item} />
      </button>
      {expandable && open ? <Detail item={item} onShow={show} /> : null}
    </li>
  );
});

/** Allow or deny, or a question of the model's own. */
const waitingKey = (item: Item): TranslationKey =>
  item.tool === "ask_user" || item.tool === "connect_app"
    ? "shell.rowStatus.asking"
    : "shell.navigation.chatAwaitingApproval";

function GroupRow({
  id,
  items,
  tr,
  locale,
}: {
  id: string;
  items: Item[];
  tr: ActivityTranslate;
  locale: string;
}) {
  const key = `group:${id}`;
  const stepOpen = useAnyOpen(items);
  const open = useOpenStore((state) => state.open[key]) ?? stepOpen;
  const text = describeGroup(
    items.map((item) => ({ ...item, delta: undefined })),
    tr,
    locale,
  );
  const lines = (at: 0 | 1) => items.reduce((sum, item) => sum + (item.delta?.[at] ?? 0), 0);
  return (
    <li className="flex flex-col">
      <button
        type="button"
        aria-expanded={open}
        onClick={() => setOpen(key, !open)}
        onMouseEnter={titleWhenCut(text)}
        className={ROW}
      >
        <StateIcon item={items[0] as Item} />
        <span dir="auto" className="min-w-0 flex-1 truncate">
          {text}
        </span>
        <LineCounts added={lines(0)} removed={lines(1)} />
        <HugeiconsIcon
          icon={open ? ChevronDownStandardIcon : ChevronRightStandardIcon}
          strokeWidth={2}
          className="size-3.5 shrink-0 text-muted-foreground rtl:-scale-x-100"
        />
      </button>
      {open ? (
        <ul className="flex flex-col ps-[calc(24px*var(--ui-space-scale,1))]">
          {items.map((item) => (
            <Row key={item.id} item={item} tr={tr} />
          ))}
        </ul>
      ) : null}
    </li>
  );
}

type ChunkProps = { groups: readonly ActivityGroup<Item>[]; tr: ActivityTranslate; locale: string };

const CHUNK_ROWS = 20;
const FIRST_CHUNKS = 3;
const ROW_HEIGHT = "30px * var(--ui-space-scale, 1)";
// WebKit before Safari 26 cannot find text in a skipped chunk.
const SKIP_FAR_CHUNKS = engineFindsSkippedContent();
const sameChunk = (a: ChunkProps, b: ChunkProps) =>
  a.tr === b.tr && a.locale === b.locale && sameGroups(a.groups, b.groups);

const FinishedChunk = memo(function FinishedChunk({ groups, tr, locale }: ChunkProps) {
  return (
    <div
      role="none"
      style={
        SKIP_FAR_CHUNKS
          ? {
              contentVisibility: "auto",
              containIntrinsicBlockSize: `auto calc(${groups.length} * ${ROW_HEIGHT})`,
            }
          : undefined
      }
    >
      {groups.map(({ id, items }) =>
        items.length > 1 ? (
          <GroupRow key={id} id={id} items={items} tr={tr} locale={locale} />
        ) : (
          <Row key={id} item={items[0] as Item} tr={tr} />
        ),
      )}
    </div>
  );
}, sameChunk);

function FinishedRows({ items }: { items: readonly Item[] }) {
  const tr = useActivityTranslate();
  const locale = useLocale();
  const [all, setAll] = useState(false);
  useEffect(() => startTransition(() => setAll(true)), []);
  const chunks = chunkFromOldest(groupActivity(items), CHUNK_ROWS);
  return (all ? chunks : chunks.slice(0, FIRST_CHUNKS)).map((chunk, at) => (
    <FinishedChunk key={chunks.length - at} groups={chunk} tr={tr} locale={locale} />
  ));
}

const itemsOf = new WeakMap<ToolActivity, { item: Item; t: Translate }>();

// One item per call, so a row whose call did not change is not drawn again.
function toolItem(tool: ToolActivity, t: Translate): Item {
  const known = itemsOf.get(tool);
  let item = known?.t === t || !tool.github ? known?.item : undefined;
  if (!item) {
    item = {
      ...inWords(tool, t),
      open: () =>
        requestJumpToMessage(tool.messageId, (message) =>
          findChatOutputTarget(message, {
            partIndex: tool.part,
            toolCallId: tool.callId,
            edited: true,
          }),
        ),
      detail: () => {
        const detail = toolDetail(readPart(tool.messageId, tool.part));
        return detail && tool.state === "running" && tool.callId
          ? { ...detail, output: tailToolOutput(stripAnsi(readLive(tool.callId))).visible.trim() }
          : detail;
      },
    };
    itemsOf.set(tool, { item, t });
  }
  return item;
}

function useActivityItems(chat: string): Item[] {
  const t = useT();
  const tools = useToolActivityStore((state) => state.items);
  const threadId = useChatRuntimeStore((state) => state.activeThreadId);
  const runId = useResearchRunStore((state) =>
    threadId ? state.latestRunByThreadId[threadId] : undefined,
  );
  const runStatus = useResearchRunStore((state) =>
    runId ? state.sessions[runId]?.run.status : undefined,
  );
  const runTitle = useResearchRunStore((state) =>
    runId ? state.sessions[runId]?.run.plan?.title : undefined,
  );
  const runMessageId = useResearchRunStore((state) =>
    runId ? state.sessions[runId]?.run.assistantMessageId : undefined,
  );
  const sideRunning = useSideChatRunning(chat);
  return useMemo(() => {
    const calls = runStatus ? withoutResearchCall(tools, runMessageId) : tools;
    const items = calls.map((tool) => toolItem(tool, t));
    if (runId && runStatus) {
      items.push({
        id: `research:${runId}`,
        messageId: runMessageId ?? undefined,
        state: researchState(runStatus),
        kind: "research",
        subject: runTitle ?? t("browser.surfaces.research"),
        open: () =>
          useBrowserStore
            .getState()
            .openSurface({ surface: "research", runId }),
      });
    }
    if (sideRunning) {
      items.push({
        id: "side",
        state: "running",
        kind: "tool",
        subject: "",
        text: t("chatExtras.activity.side"),
        open: () => useBrowserStore.getState().openSurface({ surface: "side" }),
      });
    }
    return items;
  }, [tools, runId, runStatus, runTitle, runMessageId, sideRunning, t]);
}

/** What goes on this moment. It stays in sight while the rest scrolls. */
export function ActivityNow() {
  const t = useT();
  const tr = useActivityTranslate();
  const answer = useToolActivityStore((state) => state.answer);
  const waiting = useToolActivityStore((state) => state.waiting);
  const items = useActivityItems(useBrowserStore((state) => state.chat));
  const plan = useAnswerTaskList();
  const { running } = stepsOfAnswer(items, answer?.id ?? null);
  const asks = running.find(({ id }) => waiting.has(id));
  const empty = items.length === 0 && !plan;
  const over = answer && answer.state !== "running" && !empty ? answer : null;
  const ended = over ? t(ENDED[over.state as keyof typeof ENDED]) : "";
  // A question that never got an answer.
  if (!answer && !empty && running.length === 0) return null;
  return (
    <div
      data-activity-now=""
      className="mx-[calc(8px*var(--ui-space-scale,1))] max-h-[40vh] shrink-0 overflow-y-auto overscroll-contain border-b border-panel-edge py-[calc(6px*var(--ui-space-scale,1))]"
    >
      <p role="status" className="sr-only">
        {asks ? t(waitingKey(asks)) : ended}
      </p>
      {running.length > 0 ? (
        <ul className="flex flex-col">
          {running.map((item) => (
            <Row key={item.id} item={item} tr={tr} />
          ))}
        </ul>
      ) : answer?.state === "running" ? (
        <div className={LINE}>
          <StateIcon item={{ kind: "tool", state: "running" }} />
          <span className="min-w-0 flex-1 truncate">{t("generationStats.working")}</span>
        </div>
      ) : over ? (
        <>
          <div aria-hidden="true" className={LINE}>
            <StateIcon item={{ kind: "tool", state: over.state }} />
            <span className={cn("min-w-0 flex-1 truncate", over.state === "failed" && "text-destructive")}>{ended}</span>
            <Time seconds={over.seconds} />
          </div>
          {over.notice || over.error ? (
            <p className="line-clamp-3 ps-9 pe-3 pb-1.5 text-ui-12 break-words text-muted-foreground">
              {over.notice ? t(over.notice) : over.error}
            </p>
          ) : null}
        </>
      ) : (
        <p className={cn(LINE, "text-muted-foreground")}>{t("browser.surfaces.activityEmpty")}</p>
      )}
    </div>
  );
}

const ENDED = {
  done: "browser.surfaces.workCompleted",
  failed: "browser.surfaces.workFailed",
  stopped: "browser.surfaces.workStopped",
} as const;

/** The to-dos and the steps of the last answer, and those before it behind one line. */
export function ActivitySteps() {
  const t = useT();
  const chat = useBrowserStore((state) => state.chat);
  const answerId = useToolActivityStore((state) => state.answer?.id ?? null);
  const plan = useAnswerTaskList();
  const running = useTaskListRunning();
  const waiting = useStepsWaiting();
  const { finished, earlier } = stepsOfAnswer(useActivityItems(chat), answerId);
  const failed = finished.filter((item) => item.state === "failed").length;
  return (
    <>
      {plan ? <PlanSection items={plan} running={running && !waiting} /> : null}
      {finished.length > 0 ? (
        <SummarySection
          id="steps"
          label={t("browser.surfaces.activity")}
          meta={
            <>
              {finished.length}
              {failed > 0 ? (
                <span className="text-destructive">
                  {" · "}
                  {t("browser.surfaces.activityFailed", { count: failed })}
                </span>
              ) : null}
            </>
          }
        >
          <FinishedRows key={answerId} items={finished} />
        </SummarySection>
      ) : null}
      {earlier.length > 0 ? <EarlierSteps key={chat} items={earlier} /> : null}
    </>
  );
}

function EarlierSteps({ items }: { items: readonly Item[] }) {
  const t = useT();
  const [shown, setShown] = useState(false);
  return (
    <FoldingSection
      id="earlier"
      label={t("browser.surfaces.workEarlier")}
      meta={items.length}
      open={shown}
      onToggle={() => setShown(!shown)}
    >
      <ul className="flex flex-col">
        <FinishedRows items={items} />
      </ul>
    </FoldingSection>
  );
}
