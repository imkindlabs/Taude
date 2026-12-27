// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { type AppMenuAction, offeredMenuAction } from "@/app/use-app-menu-actions";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuShortcut,
  DropdownMenuSub,
  DropdownMenuSubContent,
  DropdownMenuSubTrigger,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useWorkspaceModeStore } from "@/features/chat/stores/workspace-mode-store";
import {
  triggerShortcut,
  useShortcutAvailable,
  useShortcutLabel,
} from "@/features/settings/hooks/use-shortcut";
import { type ShortcutId, formatBindingValueLabel } from "@/features/settings/lib/keyboard-shortcuts";
import { useSettingsDialogStore } from "@/features/settings/stores/settings-dialog-store";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { isTauri } from "@/lib/api-base";
import { setDesktopFullscreen } from "@/lib/desktop-fullscreen";
import { Menu01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import type { MouseEvent, ReactElement, ReactNode } from "react";

const PANEL = "pill-menu-items w-72";

/** After the menu has closed, or closing it takes the focus from what was opened. */
function later(run: () => void): () => void {
  return () => void setTimeout(run, 0);
}

function Entry({ keys, run, children }: { keys?: string | null; run: (() => void) | null; children: ReactNode }) {
  return (
    <DropdownMenuItem disabled={!run} onSelect={run ? later(run) : undefined}>
      <span className="truncate">{children}</span>
      {keys ? <DropdownMenuShortcut className="ps-4 tracking-normal">{keys}</DropdownMenuShortcut> : null}
    </DropdownMenuItem>
  );
}

/** What a shortcut does, by its own name and with the keys the person gave it. */
function Shortcut({ id, children }: { id: ShortcutId; children?: ReactNode }) {
  const t = useT();
  const available = useShortcutAvailable(id, false);
  return (
    <Entry keys={useShortcutLabel(id)} run={available ? () => void triggerShortcut(id) : null}>
      {children ?? t(`settings.keyboardShortcuts.actions.${id}.label` as Parameters<typeof t>[0])}
    </Entry>
  );
}

/** What the Mac menu bar offers too. */
function Action({ action, chord, children }: { action: AppMenuAction; chord?: string; children: ReactNode }) {
  return (
    <Entry keys={chord ? formatBindingValueLabel(chord) : null} run={offeredMenuAction(action)}>
      {children}
    </Entry>
  );
}

/** Help that leads nowhere on this copy, such as release notes it has no page for, is left out. */
function Help({ action, children }: { action: AppMenuAction; children: ReactNode }) {
  return offeredMenuAction(action) ? <Action action={action}>{children}</Action> : null;
}

function Group({ name, children }: { name: string; children: ReactNode }) {
  return (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger>{name}</DropdownMenuSubTrigger>
      <DropdownMenuSubContent className={PANEL}>{children}</DropdownMenuSubContent>
    </DropdownMenuSub>
  );
}

function FileEntries() {
  const t = useT();
  const code = useWorkspaceModeStore((state) => state.mode === "code");
  return (
    <>
      <Shortcut id="newChat">{t(code ? "shell.navigation.newSession" : "shell.navigation.newChat")}</Shortcut>
      <Shortcut id="newTemporaryChat" />
      <DropdownMenuSeparator />
      <Action action="open-folder">{t("chatComposer.workspace.openFolder")}</Action>
      <DropdownMenuSeparator />
      <Shortcut id="openSettings">{t("shell.navigation.settings")}</Shortcut>
      {isTauri ? (
        <>
          <DropdownMenuSeparator />
          <Entry
            run={() =>
              void import("@tauri-apps/api/window")
                .then(({ getCurrentWindow }) => getCurrentWindow().close())
                .catch(() => undefined)
            }
          >
            {t("desktopShell.close")}
          </Entry>
        </>
      ) : null}
    </>
  );
}

function ViewEntries() {
  const t = useT();
  return (
    <>
      <Shortcut id="openCommandPalette" />
      <Shortcut id="toggleSidebar" />
      <Shortcut id="toggleSidePanel" />
      <DropdownMenuSeparator />
      <Shortcut id="openSidePanelChanges">{t("browser.file.changes")}</Shortcut>
      <Shortcut id="openSidePanelFiles">{t("browser.surfaces.files")}</Shortcut>
      <Shortcut id="openSidePanelTerminal">{t("browser.surfaces.terminal")}</Shortcut>
      <Shortcut id="openSidePanelSideChat">{t("browser.surfaces.side")}</Shortcut>
      <Shortcut id="newBrowserTab" />
      <DropdownMenuSeparator />
      <Shortcut id="findInPage" />
      <DropdownMenuSeparator />
      <Action action="actual-size" chord="Mod+Digit0">{t("desktopShell.menu.actualSize")}</Action>
      <Action action="zoom-in" chord="Mod+Equal">{t("shell.zoom.zoomIn")}</Action>
      <Action action="zoom-out" chord="Mod+Minus">{t("shell.zoom.zoomOut")}</Action>
      {isTauri ? (
        <>
          <DropdownMenuSeparator />
          <Entry keys="F11" run={() => void setDesktopFullscreen().catch(() => undefined)}>
            {t("desktopShell.menu.fullscreen")}
          </Entry>
        </>
      ) : null}
    </>
  );
}

function GoEntries() {
  const t = useT();
  return (
    <>
      <Action action="back" chord="Alt+ArrowLeft">{t("desktopShell.goBack")}</Action>
      <Action action="forward" chord="Alt+ArrowRight">{t("desktopShell.goForward")}</Action>
      <DropdownMenuSeparator />
      <Shortcut id="previousChat" />
      <Shortcut id="nextChat" />
      <Shortcut id="nextChatNeedingAttention" />
      <DropdownMenuSeparator />
      <Action action="go-projects">{t("shell.navigation.projects")}</Action>
      <Action action="go-library">{t("shell.navigation.library")}</Action>
      <Action action="go-hub">{t("shell.navigation.hub")}</Action>
      <Action action="go-images">{t("shell.navigation.images")}</Action>
      <Action action="go-video">{t("shell.navigation.video")}</Action>
      <Action action="go-audio">{t("shell.navigation.audio")}</Action>
      <DropdownMenuSeparator />
      <Shortcut id="searchChats" />
    </>
  );
}

function HelpEntries() {
  const t = useT();
  return (
    <>
      <Help action="help-documentation">{t("shell.helpMenu.documentation")}</Help>
      <Shortcut id="openKeyboardShortcuts" />
      <Help action="help-whats-new">{t("shell.helpMenu.whatsNew")}</Help>
      <DropdownMenuSeparator />
      <Help action="help-troubleshooting">{t("shell.helpMenu.troubleshooting")}</Help>
      <Help action="help-system-status">{t("shell.helpMenu.systemStatus")}</Help>
      <Help action="help-send-feedback">{t("shell.helpMenu.sendFeedback")}</Help>
      <DropdownMenuSeparator />
      <Entry run={() => useSettingsDialogStore.getState().openDialog("about")}>{t("settings.tabs.about")}</Entry>
    </>
  );
}

/** The app's menu where the system has no menu bar of its own: everything it can do, with its keys. */
export function WindowMenu({ className, iconClass }: { className: string; iconClass: string }): ReactElement {
  const t = useT();
  const stopDrag = (event: MouseEvent) => event.stopPropagation();
  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger asChild={true}>
        <button
          type="button"
          title={t("desktopShell.menu.title")}
          aria-label={t("desktopShell.menu.title")}
          onMouseDown={stopDrag}
          onDoubleClick={stopDrag}
          className={className}
        >
          <HugeiconsIcon icon={Menu01Icon} strokeWidth={1.75} className={iconClass} />
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" sideOffset={4} className="pill-menu-items w-40">
        <Group name={t("desktopShell.menu.file")}>
          <FileEntries />
        </Group>
        <Group name={t("desktopShell.menu.view")}>
          <ViewEntries />
        </Group>
        <Group name={t("desktopShell.menu.go")}>
          <GoEntries />
        </Group>
        <Group name={t("shell.navigation.help")}>
          <HelpEntries />
        </Group>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
