// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { CommandGroup, CommandItem, CommandSeparator } from "@/components/ui/command";
import { useIsAccountOwner } from "@/features/auth";
import { DIALOG_SETTINGS_SEARCH_INDEX } from "@/features/settings/dialog-search-index";
import {
  type FoundSetting,
  findSettings,
  renderedSearchEntries,
  settingsSearchRows,
} from "@/features/settings/settings-search";
import { settingsTabVisible } from "@/features/settings/settings-tab-visibility";
import { SETTINGS_TABS, type SettingsTab } from "@/features/settings/stores/settings-dialog-store";
import { useFullInstallUpgrade } from "@/hooks/use-full-install-upgrade";
import { findMessage, type TranslationKey, useT } from "@/i18n";
import { useHubSource } from "@/lib/hf-endpoint";
import { Settings01Icon } from "@/lib/hugeicons-derived";
import { HugeiconsIcon } from "@hugeicons/react";
import { useCommandState } from "cmdk";
import { useEffect, useMemo } from "react";

const TAB_LABELS: Partial<Record<SettingsTab, TranslationKey>> = {
  "linked-devices": "settings.tabs.linkedDevices",
  general: "settings.tabs.general",
  profile: "settings.tabs.profile",
  accounts: "settings.tabs.accounts",
  appearance: "settings.tabs.appearance",
  resources: "settings.tabs.resources",
  chat: "settings.tabs.chat",
  personalization: "settings.tabs.personalization",
  voice: "settings.tabs.voice",
  connections: "settings.tabs.connections",
  connectors: "settings.tabs.connectors",
  library: "shell.navigation.library",
  data: "settings.tabs.data",
  "import-export": "settings.tabs.importExport",
  knowledge: "settings.tabs.knowledge",
  characters: "settings.tabs.characters",
  assistants: "settings.tabs.assistants",
  sandbox: "settings.tabs.sandbox",
  "web-search": "settings.tabs.webSearch",
  "api-keys": "settings.tabs.apiKeys",
  "remote-lan": "settings.tabs.remoteLan",
  agents: "settings.tabs.agents",
  "keyboard-shortcuts": "settings.tabs.keyboardShortcuts",
  browser: "browser.settingsTitle",
  "computer-use": "computerUse.settings.title",
  code: "settings.code.title",
  debugging: "settings.tabs.debugging",
  about: "settings.tabs.about",
};

/** The settings that answer to the words typed: whole pages, and single rows to jump to. */
export function CommandPaletteSettings({
  rowClassName,
  onPick,
  onRows,
}: {
  rowClassName: string;
  onPick: (found: FoundSetting) => void;
  /** New rows are in the list. They come after the list has chosen its first one. */
  onRows: () => void;
}) {
  const t = useT();
  const query = useCommandState((state) => state.search);
  const isOwner = useIsAccountOwner();
  const hubSource = useHubSource();
  const canUpgradeToFullInstall = useFullInstallUpgrade() !== null;
  const pages = useMemo(
    () =>
      SETTINGS_TABS.filter((tab) => settingsTabVisible(tab, isOwner)).map((tab) => {
        const key = TAB_LABELS[tab];
        return {
          tab,
          name: key ? t(key) : tab,
          rows: settingsSearchRows(
            renderedSearchEntries(
              DIALOG_SETTINGS_SEARCH_INDEX,
              tab,
              hubSource,
              isOwner,
              canUpgradeToFullInstall,
            ),
            tab,
            t,
            findMessage,
          ),
        };
      }),
    [t, isOwner, hubSource, canUpgradeToFullInstall],
  );
  const found = useMemo(() => findSettings(query, pages), [query, pages]);
  useEffect(() => {
    if (found.length === 0) return;
    const frame = window.requestAnimationFrame(onRows);
    return () => window.cancelAnimationFrame(frame);
  }, [found, onRows]);

  if (found.length === 0) return null;
  return (
    <>
      <CommandSeparator />
      <CommandGroup heading={t("shell.navigation.settings")} className="p-0">
        {found.map((one) => (
          <CommandItem
            // The list reads a row's keywords once, so each search gets rows of its own. The words typed are
            // the keyword: what is here has been matched already.
            key={`${query}\n${one.tab}\n${one.label ?? ""}`}
            value={`${one.label ?? one.name} ${one.name} ${one.tab}`}
            keywords={[query]}
            className={rowClassName}
            onSelect={() => onPick(one)}
          >
            <HugeiconsIcon icon={Settings01Icon} strokeWidth={1.75} />
            <span className="min-w-0 truncate">{one.label ?? one.name}</span>
            {one.label ? (
              <span
                // In the shortcut's place, which also keeps the row's own tick away.
                data-slot="command-shortcut"
                className="ml-auto shrink-0 pl-3 text-ui-12 text-muted-foreground"
              >
                {one.name}
              </span>
            ) : null}
          </CommandItem>
        ))}
      </CommandGroup>
    </>
  );
}
