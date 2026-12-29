// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuShortcut,
  DropdownMenuSub,
  DropdownMenuSubContent,
  DropdownMenuSubTrigger,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import {
  Tooltip,
  TooltipContent,
  TooltipTrigger,
} from "@/components/ui/tooltip";
import { useChatFavoritesStore } from "@/features/library/chats/favorites-store";
import { resumesThought } from "@/features/model-picker";
import { isNpuModelId } from "@/features/npu";
import { useShortcutLabel } from "@/features/settings";
import type { ShortcutId } from "@/features/settings";
import { triggerShortcut, useShortcutAvailable } from "@/features/settings/hooks/use-shortcut";
import { openPullDialog, usePullOf } from "@/features/github/pull-requests";
import { PullSign } from "@/features/github/pull-sign";
import { type TranslationKey, useLocale, useT } from "@/i18n";
import { isDownloadCancelled } from "@/lib/native-files";
import { toast } from "@/lib/toast";
import { TemporaryChatIcon } from "@/lib/temporary-chat-icon";
import { cn } from "@/lib/utils";
import { Cancel01Icon, MoreHorizontalIcon, Tick02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useNavigate } from "@tanstack/react-router";
import { DeleteIcon } from "lucide-react";
import {
  type ComponentProps,
  type KeyboardEvent,
  type ReactNode,
  Suspense,
  lazy,
  useRef,
  useState,
  useSyncExternalStore,
} from "react";
import { type SidebarItem, renameChatItem } from "../hooks/use-chat-sidebar-items";
import { useChatPreferencesStore } from "../stores/chat-preferences-store";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { formatWakeTime, sleepPresets } from "../utils/chat-sleep";
import { redactThen } from "../utils/redact-chat";
import { VIEW_LEVELS, VIEW_LEVEL_NAMES, viewLevelOf } from "../utils/display-visibility";
import {
  type ActiveChatMenu,
  useActiveChatMenuStore,
} from "../stores/active-chat-menu-store";
import { requestThreadCompaction } from "../stores/compact-request-store";
import { OWN_CHAT } from "@/lib/own-window";
import { isExternalModelId } from "../external-providers";
import { backToMainWindow } from "../utils/own-window";
import {
  liveThreadBranch,
  liveThreadRunning,
  subscribeLiveThreadViews,
} from "../utils/live-thread-head";
import {
  hasPreStreamRunReservation,
  subscribePreStreamRunReservations,
} from "../utils/pre-stream-run-reservation";
import {
  type ConversationExportFormat,
  chatExportOptions,
  exportConversationByFormat,
  getSidebarItemThreadIds,
} from "./chat-row-menu";
import {
  OpenChatFolderItem,
  UploadToChatFolderItem,
} from "./open-chat-folder-item";
import { ExportFormatItems } from "./export-format-items";
import { PermissionMenuLabel, PermissionModeMenuItems, useActivePermissionMode } from "../permission-mode-select";

const MENU = "library-actions-menu pill-menu-items";
const ICON = "size-icon";
const LABEL = "px-3 pb-1 pt-2 font-normal text-muted-foreground";
/** The header's "…" buttons. Open reads aria-expanded: the trigger's tooltip overwrites data-state. */
export const CHAT_MENU_TRIGGER =
  "flex size-[calc(30px*var(--ui-space-scale,1))] cursor-pointer items-center justify-center rounded-md text-nav-fg transition-colors hover:bg-nav-surface-hover hover:text-black focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring aria-expanded:bg-nav-surface-hover aria-expanded:text-black dark:hover:text-white dark:aria-expanded:text-white";
export const CHAT_MENU = MENU;
const MOVE_TO_LIST =
  "no-scrollbar -my-0.5 max-h-[calc(260px*var(--ui-space-scale,1))] overflow-y-auto overscroll-contain";

// Lazy: the scheduled tasks module loads with /tasks.
const TaskDialog = lazy(() =>
  import("@/features/scheduled-tasks/task-dialog").then((m) => ({
    default: m.TaskDialog,
  })),
);

function Shortcut({ id }: { id: ShortcutId }) {
  const label = useShortcutLabel(id);
  return label ? <DropdownMenuShortcut>{label}</DropdownMenuShortcut> : null;
}

/** The sidebar row's Sleep submenu, for the open chat. */
function SleepSubmenu({ sleep }: { sleep: NonNullable<ActiveChatMenu["sleep"]> }) {
  const t = useT();
  const locale = useLocale();
  const now = Date.now();
  return (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger>
        {t("shell.sleep.sleep")}
      </DropdownMenuSubTrigger>
      <DropdownMenuSubContent className={cn(MENU, "w-64")}>
        {sleepPresets(new Date(now)).map((preset) => (
          <DropdownMenuItem key={preset.id} onSelect={() => sleep.until(preset.at)}>
            <span className="truncate tabular-nums">
              {t(`shell.sleep.${preset.id}` as TranslationKey)}
              <span className="text-muted-foreground">
                {" · "}
                {formatWakeTime(preset.at, now, locale)}
              </span>
            </span>
          </DropdownMenuItem>
        ))}
        {sleep.generating ? (
          <>
            <DropdownMenuSeparator className="mx-3" />
            <DropdownMenuItem onSelect={sleep.whenFinished}>{t("shell.sleep.whenFinished")}</DropdownMenuItem>
          </>
        ) : null}
        <DropdownMenuSeparator className="mx-3" />
        <DropdownMenuItem onSelect={sleep.custom}>{t("shell.sleep.custom")}</DropdownMenuItem>
      </DropdownMenuSubContent>
    </DropdownMenuSub>
  );
}

/** How much of the model's work the chat shows; Settings > Chat has the same choice. */
function ViewSubmenu() {
  const t = useT();
  const now = useChatPreferencesStore(viewLevelOf);
  return (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger>
        {t("settings.chat.view.menu")}
        <span className="ms-auto truncate ps-3 text-muted-foreground">{t(`settings.chat.view.${now ?? "own"}`)}</span>
      </DropdownMenuSubTrigger>
      <DropdownMenuSubContent className={cn(MENU, "w-80")}>
        {VIEW_LEVEL_NAMES.map((level) => (
          <DropdownMenuItem
            key={level}
            role="menuitemradio"
            aria-checked={now === level}
            className="items-start gap-2 py-2"
            onSelect={() => useChatPreferencesStore.setState(VIEW_LEVELS[level])}
          >
            <span className="min-w-0 flex-1">
              <span className="block">{t(`settings.chat.view.${level}`)}</span>
              <span className="block text-ui-12 text-muted-foreground">{t(`settings.chat.view.${level}Hint`)}</span>
            </span>
            {now === level ? <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="mt-0.5 size-4 shrink-0" /> : null}
          </DropdownMenuItem>
        ))}
      </DropdownMenuSubContent>
    </DropdownMenuSub>
  );
}

/** What the model may do without asking, as under the message box. */
function PermissionSubmenu() {
  const t = useT();
  const active = useActivePermissionMode();
  const confirmFullAccess = useChatRuntimeStore((state) => state.setBypassConfirmOpen);
  return (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger>
        {t("shell.permissions")}
        <span className="ms-auto truncate ps-3 text-muted-foreground">{t(active.labelKey)}</span>
      </DropdownMenuSubTrigger>
      <DropdownMenuSubContent className="unsloth-plus-menu w-[calc(330px*var(--ui-space-scale,1))]">
        <PermissionMenuLabel sandboxControls={true} />
        {/* After the menu has closed, or closing it takes the focus from the warning. */}
        <PermissionModeMenuItems onRequestFullAccess={() => setTimeout(() => confirmFullAccess(true), 0)} />
      </DropdownMenuSubContent>
    </DropdownMenuSub>
  );
}

export function FindInChatItem() {
  const t = useT();
  return (
    <DropdownMenuItem onSelect={() => setTimeout(() => triggerShortcut("findInPage"), 0)}>
      {t("chatMenu.find")}
      <Shortcut id="findInPage" />
    </DropdownMenuItem>
  );
}

function Item({
  children,
  onSelect,
  accel,
  sign,
  destructive,
  disabled,
}: {
  children: ReactNode;
  onSelect: () => void;
  /** The key that picks it while the menu is open. */
  accel?: string;
  sign?: ReactNode;
  destructive?: boolean;
  disabled?: boolean;
}) {
  return (
    <DropdownMenuItem
      onSelect={onSelect}
      disabled={disabled}
      variant={destructive ? "destructive" : "default"}
      data-accel={accel?.toLowerCase()}
      aria-keyshortcuts={accel}
    >
      <span className="truncate">{children}</span>
      {accel ? (
        <DropdownMenuShortcut>
          {accel === "Delete" ? (
            <DeleteIcon strokeWidth={1.75} className={ICON} aria-hidden={true} />
          ) : (
            accel
          )}
        </DropdownMenuShortcut>
      ) : null}
      {sign}
    </DropdownMenuItem>
  );
}

function TemporaryChatButton({
  temporary,
  onToggle,
}: {
  temporary: boolean;
  onToggle: () => void;
}) {
  const t = useT();
  const keys = useShortcutLabel("newTemporaryChat");
  const label = t(temporary ? "temporaryChat.leave" : "chatExtras.headerMenu.temporaryOn");
  return (
    <Tooltip>
      <TooltipTrigger asChild={true}>
        <button
          type="button"
          onClick={temporary ? () => redactThen(onToggle) : onToggle}
          className={cn(
            "flex shrink-0 cursor-pointer items-center justify-center rounded-md transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring",
            temporary
              ? "me-1 h-[calc(26px*var(--ui-space-scale,1))] gap-1.5 bg-wash-10 px-2.5 text-ui-12p5 font-medium text-foreground hover:bg-wash-15"
              : "size-[calc(30px*var(--ui-space-scale,1))] text-nav-fg hover:bg-nav-surface-hover hover:text-black dark:hover:text-white",
          )}
          aria-label={label}
        >
          {temporary ? (
            <>
              <HugeiconsIcon icon={Cancel01Icon} strokeWidth={2} className="size-3.5" />
              {label}
            </>
          ) : (
            <HugeiconsIcon icon={TemporaryChatIcon} strokeWidth={1.75} className="size-icon" />
          )}
        </button>
      </TooltipTrigger>
      <TooltipContent side="bottom" sideOffset={6} className="tooltip-compact">
        {temporary ? t("temporaryChat.leaveHint") : label}
        {keys ? <span className="ms-2 opacity-60">{keys}</span> : null}
      </TooltipContent>
    </Tooltip>
  );
}

function ChatMenuItems({
  menu,
  onAddScheduledTask,
}: {
  menu: ActiveChatMenu;
  onAddScheduledTask: () => void;
}) {
  const t = useT();
  const pull = usePullOf(menu.item.id);
  const preStreamRunActive = useSyncExternalStore(
    subscribePreStreamRunReservations,
    () => hasPreStreamRunReservation([menu.item.id]),
    () => false,
  );
  const liveRunActive = useSyncExternalStore(
    subscribeLiveThreadViews,
    () => liveThreadRunning(menu.item.id),
    () => false,
  );
  const busy = useChatRuntimeStore((state) =>
    state.modelLoading || Boolean(state.runningByThreadId[menu.item.id]),
  ) || preStreamRunActive || liveRunActive;
  const compact = () => {
    const runtime = useChatRuntimeStore.getState();
    if (
      menu.item.type !== "single" ||
      runtime.modelLoading ||
      runtime.runningByThreadId[menu.item.id] ||
      hasPreStreamRunReservation([menu.item.id]) ||
      liveThreadRunning(menu.item.id)
    ) return;
    if (!liveThreadBranch(menu.item.id)?.length) {
      toast.info(t("chatMenu.compactEmpty"));
      return;
    }
    // A cloud connection summarizes, which needs neither tools nor a resumable local model.
    if (!isExternalModelId(runtime.params.checkpoint) && (!runtime.supportsTools || !(resumesThought({
      loadedIsGguf: runtime.loadedIsGguf,
      loadedIsMlx: runtime.loadedIsMlx,
      activeGgufVariant: runtime.activeGgufVariant,
      activeNativePathToken: runtime.activeNativePathToken,
      checkpoint: runtime.params.checkpoint,
    }) || isNpuModelId(runtime.params.checkpoint)))) {
      toast.info(t("chatMenu.compactUnsupported"));
      return;
    }
    requestThreadCompaction(menu.item.id);
  };
  const favorite = useChatFavoritesStore((state) =>
    state.chatIds.includes(menu.item.id),
  );
  // As the Library exports one: each thread behind the chat, a comparison's two included.
  const exportAs = async (format: ConversationExportFormat) => {
    try {
      for (const id of getSidebarItemThreadIds(menu.item)) {
        await exportConversationByFormat(id, format);
      }
    } catch (error) {
      if (!isDownloadCancelled(error)) {
        toast.error(t("settings.data.exportFailed"));
      }
    }
  };
  return (
    <>
      <OpenInSubmenu menu={menu} />
      <DropdownMenuSeparator className="mx-3" />
      <Item onSelect={menu.togglePin} accel="P">
        {t(menu.pinned ? "settings.data.library.unpin" : "settings.data.library.pin")}
      </Item>
      <Item onSelect={menu.toggleUnread} accel="U">
        {t(menu.unread ? "shell.selection.markRead" : "shell.selection.markUnread")}
      </Item>
      <Item onSelect={menu.rename} accel="R">
        {t("common.rename")}
      </Item>
      <FindInChatItem />
      <DropdownMenuSeparator className="mx-3" />
      <DropdownMenuSub>
        <DropdownMenuSubTrigger>{t("shell.sections.moveTo")}</DropdownMenuSubTrigger>
        <DropdownMenuSubContent
          className={cn(
            MENU,
            "max-h-[var(--radix-dropdown-menu-content-available-height)] w-56 overflow-y-auto",
          )}
        >
          <DropdownMenuLabel className={LABEL}>
            {t("shell.navigation.projects")}
          </DropdownMenuLabel>
          <Item onSelect={menu.newProject}>{t("library.chats.toolbar.newProject")}</Item>
          {menu.projects.length > 0 && (
            <div className={MOVE_TO_LIST}>
              {menu.projects.map((entry) => (
                <Item key={entry.id} onSelect={() => menu.moveToProject(entry.id)}>
                  {entry.name}
                </Item>
              ))}
            </div>
          )}
          {menu.project && (
            <Item onSelect={() => menu.moveToProject(null)}>
              {menu.project.name
                ? t("shell.sections.removeFrom", { name: menu.project.name })
                : t("shell.sections.removeFromProject")}
            </Item>
          )}
          <DropdownMenuSeparator className="mx-3" />
          <DropdownMenuLabel className={LABEL}>
            {t("shell.sections.sectionsHeading")}
          </DropdownMenuLabel>
          <Item onSelect={menu.newSection}>{t("shell.sections.newSection")}</Item>
          {menu.sections.length > 0 && (
            <div className={MOVE_TO_LIST}>
              {menu.sections.map((entry) => (
                <Item key={entry.id} onSelect={() => menu.moveToSection(entry.id)}>
                  {entry.name}
                </Item>
              ))}
            </div>
          )}
          {menu.section && (
            <Item onSelect={() => menu.moveToSection(null)}>
              {t("shell.sections.removeFrom", { name: menu.section.name })}
            </Item>
          )}
        </DropdownMenuSubContent>
      </DropdownMenuSub>
      <DropdownMenuSeparator className="mx-3" />
      <Item onSelect={menu.fork} disabled={!menu.canFork} accel="F">
        {t("library.chats.menu.fork")}
      </Item>
      {menu.item.type === "single" ? (
        <Item onSelect={menu.copyLink} accel="L">
          {t("linkMenu.copyLink")}
        </Item>
      ) : null}
      {pull && menu.project ? (
        <Item
          sign={<PullSign pull={pull} className="ms-auto size-icon" />}
          onSelect={() => openPullDialog({ projectId: menu.project?.id ?? "", threadId: menu.item.id })}
        >
          {t("shell.pull.label", { number: pull.number })}
        </Item>
      ) : null}
      <PermissionSubmenu />
      <DropdownMenuSub>
        <DropdownMenuSubTrigger>{t("chatMenu.others")}</DropdownMenuSubTrigger>
        <DropdownMenuSubContent className={cn(MENU, "w-64")}>
          <Item onSelect={compact} disabled={menu.item.type !== "single" || busy}>
            {t("chatMenu.compact")}
          </Item>
          <ViewSubmenu />
          <DropdownMenuSeparator className="mx-3" />
          <DropdownMenuSub>
            <DropdownMenuSubTrigger>{t("chatMenu.copy")}</DropdownMenuSubTrigger>
            <DropdownMenuSubContent className={cn(MENU, "w-56")}>
              <DropdownMenuItem onSelect={menu.copyMarkdown}>
                {t("settings.keyboardShortcuts.actions.copyChatAsMarkdown.label")}
                <Shortcut id="copyChatAsMarkdown" />
              </DropdownMenuItem>
              <DropdownMenuItem onSelect={menu.copySessionId}>
                {t("settings.keyboardShortcuts.actions.copySessionId.label")}
                <Shortcut id="copySessionId" />
              </DropdownMenuItem>
            </DropdownMenuSubContent>
          </DropdownMenuSub>
          <DropdownMenuSub>
            <DropdownMenuSubTrigger>{t("common.export")}</DropdownMenuSubTrigger>
            <DropdownMenuSubContent className={cn(MENU, "w-48")}>
              <ExportFormatItems
                options={chatExportOptions().map(({ label, format }) => ({
                  key: format,
                  label,
                }))}
                onSelect={(format) => void exportAs(format)}
                subContentClassName={cn(MENU, "w-48")}
              />
            </DropdownMenuSubContent>
          </DropdownMenuSub>
          <DropdownMenuSeparator className="mx-3" />
          <Item
            onSelect={() =>
              useChatFavoritesStore.getState().setChats([menu.item.id], !favorite)
            }
          >
            {t(favorite ? "library.menu.removeFromFavorites" : "library.menu.addToFavorites")}
          </Item>
          <Item onSelect={onAddScheduledTask}>{t("chatMenu.addScheduledTask")}</Item>
          {menu.sleep ? <SleepSubmenu sleep={menu.sleep} /> : null}
          <UploadToChatFolderItem item={menu.item} Item={PlainItem} />
        </DropdownMenuSubContent>
      </DropdownMenuSub>
      <DropdownMenuSeparator className="mx-3" />
      <Item onSelect={menu.archive} accel="A">
        {t(menu.archived ? "settings.data.library.unarchive" : "settings.data.library.archive")}
      </Item>
      <Item onSelect={menu.remove} destructive={true} accel="Delete">
        {t("common.delete")}
      </Item>
    </>
  );
}

/** Other places to see this chat's work in. */
function OpenInSubmenu({ menu }: { menu: ActiveChatMenu }) {
  const t = useT();
  const navigate = useNavigate();
  const project = menu.project;
  const terminal = useShortcutAvailable("openSidePanelTerminal", false);
  return (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger>{t("chatMenu.openIn")}</DropdownMenuSubTrigger>
      <DropdownMenuSubContent className={cn(MENU, "w-56")}>
        {OWN_CHAT ? (
          <Item onSelect={() => void backToMainWindow()}>{t("chatMenu.mainWindow")}</Item>
        ) : menu.openWindow ? (
          <Item onSelect={menu.openWindow}>{t("chatMenu.newWindow")}</Item>
        ) : null}
        {project ? (
          <Item onSelect={() => void navigate({ to: "/chat", search: { project: project.id } })}>
            {t("chatMenu.projectPage")}
          </Item>
        ) : null}
        <OpenChatFolderItem item={menu.item} Item={PlainItem} />
        {/* After the menu has closed, or closing it takes the focus back. */}
        {terminal ? (
          <Item onSelect={() => setTimeout(() => triggerShortcut("openSidePanelTerminal"), 0)}>
            {t("chatMenu.terminal")}
          </Item>
        ) : null}
      </DropdownMenuSubContent>
    </DropdownMenuSub>
  );
}

/** An entry that brings an icon of its own, without it: this menu is words only. */
function PlainItem({ className, ...props }: ComponentProps<typeof DropdownMenuItem>) {
  return <DropdownMenuItem {...props} className={cn(className, "[&>svg]:hidden")} />;
}

/** While the menu is open, the letter beside an entry picks it. */
function pickByLetter(event: KeyboardEvent<HTMLElement>): void {
  const menu = event.currentTarget;
  if (event.ctrlKey || event.metaKey || event.altKey) return;
  // In a submenu letters look for an entry by its first letters, as everywhere.
  if (event.target instanceof Element && event.target.closest("[role=menu]") !== menu) return;
  const key = event.key === "Backspace" ? "delete" : event.key.toLowerCase();
  const entry = [...menu.querySelectorAll<HTMLElement>("[data-accel]")].find((one) => one.dataset.accel === key);
  if (!entry) return;
  event.preventDefault();
  entry.click();
}

export function ChatHeaderMenu({
  temporary,
  onToggleTemporary,
}: {
  temporary: boolean;
  onToggleTemporary: () => void;
}) {
  const menu = useActiveChatMenuStore((state) => state.menu);
  if (!temporary && menu) {
    return null;
  }
  return (
    <TemporaryChatButton temporary={temporary} onToggle={onToggleTemporary} />
  );
}

/** The chat's name. One click turns it into a text field, right where it stands. */
function ChatName({ item, editing, onEdit }: {
  item: SidebarItem;
  editing: boolean;
  onEdit: (editing: boolean) => void;
}) {
  const t = useT();
  const [draft, setDraft] = useState(item.title);
  // Shown at once; the chat list says the same a moment later.
  const [renamed, setRenamed] = useState<{ from: string; to: string } | null>(null);
  if (renamed && renamed.from !== item.title) setRenamed(null);
  const name = renamed?.to ?? item.title;
  const [wasEditing, setWasEditing] = useState(false);
  if (editing !== wasEditing) {
    setWasEditing(editing);
    if (editing) setDraft(name);
  }
  const end = (keep: boolean) => {
    if (!editing) return;
    onEdit(false);
    const title = draft.trim();
    if (!keep || !title || title === name) return;
    setRenamed({ from: item.title, to: title });
    renameChatItem(item, title).catch((error: unknown) => {
      setRenamed(null);
      toast.error(t("shell.toast.failedToRenameChat"), {
        description: error instanceof Error ? error.message : undefined,
      });
    });
  };
  const box = "h-[calc(28px*var(--ui-space-scale,1))] rounded-md px-2 text-ui-13p5 font-medium text-foreground";
  if (editing) {
    return (
      <span className="relative inline-grid min-w-16 max-w-full items-center">
        {/* As wide as what is typed. */}
        <span aria-hidden={true} className={cn(box, "invisible flex items-center overflow-hidden whitespace-pre")}>
          {draft || " "}
        </span>
        <input
          autoFocus={true}
          value={draft}
          maxLength={120}
          aria-label={t("shell.dialog.renameChat.title")}
          onFocus={(event) => event.currentTarget.select()}
          onChange={(event) => setDraft(event.target.value)}
          onBlur={() => end(true)}
          onKeyDown={(event) => {
            if (event.nativeEvent.isComposing) return;
            if (event.key === "Enter") end(true);
            else if (event.key === "Escape") end(false);
            else return;
            event.preventDefault();
            event.stopPropagation();
          }}
          className={cn(box, "absolute inset-0 w-full bg-nav-surface-hover outline-none")}
        />
      </span>
    );
  }
  return (
    <Tooltip>
      <TooltipTrigger asChild={true}>
        <button
          type="button"
          onClick={() => onEdit(true)}
          className={cn(
            box,
            "min-w-0 cursor-text truncate transition-colors hover:bg-nav-surface-hover focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring",
          )}
        >
          {name}
        </button>
      </TooltipTrigger>
      <TooltipContent side="bottom" sideOffset={6} className="tooltip-compact">
        {t("common.rename")}
      </TooltipContent>
    </Tooltip>
  );
}

/** `threadId` guards against a menu left from the previous chat. */
export function ChatTitleMenu({
  threadId,
  fallback,
}: {
  threadId: string | null | undefined;
  fallback?: ReactNode;
}) {
  const t = useT();
  const menu = useActiveChatMenuStore((state) => state.menu);
  const [taskProject, setTaskProject] = useState<string | null | undefined>();
  const [naming, setNaming] = useState(false);
  const nameNext = useRef(false);
  if (!menu || !threadId || menu.item.id !== threadId) {
    return fallback ?? null;
  }
  return (
    <>
      <span data-find-skip="" className="ms-1 flex h-[var(--studio-chat-control-height,34px)] min-w-0 max-w-[min(36rem,60vw)] shrink items-center gap-0.5">
        <ChatName
          key={menu.item.id}
          item={menu.item}
          editing={naming}
          onEdit={setNaming}
        />
        <DropdownMenu>
          <DropdownMenuTrigger asChild={true}>
            <button
              type="button"
              aria-label={`${t("chatMenu.more")}: ${menu.item.title}`}
              className="chat-title-trigger flex size-[calc(28px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-nav-surface-hover hover:text-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring aria-expanded:bg-nav-surface-hover aria-expanded:text-foreground"
            >
              <HugeiconsIcon icon={MoreHorizontalIcon} strokeWidth={2} className="size-icon" />
            </button>
          </DropdownMenuTrigger>
          <DropdownMenuContent
            align="start"
            sideOffset={6}
            onKeyDown={pickByLetter}
            // The text field takes the focus once the menu has let go of it.
            onCloseAutoFocus={(event) => {
              if (!nameNext.current) return;
              nameNext.current = false;
              event.preventDefault();
              setNaming(true);
            }}
            className={cn(MENU, "w-60 data-[align=start]:ml-0")}
          >
            <ChatMenuItems
              menu={{ ...menu, rename: () => (nameNext.current = true) }}
              onAddScheduledTask={() => setTaskProject(menu.project?.id ?? null)}
            />
          </DropdownMenuContent>
        </DropdownMenu>
      </span>
      {taskProject !== undefined && (
        <Suspense fallback={null}>
          <TaskDialog
            task={null}
            initialProjectId={taskProject}
            chat={{ id: menu.item.id, title: menu.item.title }}
            onClose={() => setTaskProject(undefined)}
          />
        </Suspense>
      )}
    </>
  );
}
