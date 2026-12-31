// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { ReactNode } from "react";
import {
  DropdownMenuCheckboxItem,
  DropdownMenuItem,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuSub,
  DropdownMenuSubContent,
  DropdownMenuSubTrigger,
} from "@/components/ui/dropdown-menu";
import { daysText } from "@/features/chat/lib/sidebar-list";
import {
  PROJECTS_SECTION_KEY,
  SIDEBAR_ACTIVE_DAYS,
  type SidebarGroupBy,
  type SidebarListSort,
  sidebarListChanged,
  useSidebarOrganizationStore,
} from "@/features/chat/stores/sidebar-organization-store";
import { type TranslationKey, useLocale, useT } from "@/i18n";

const GROUPS: [SidebarGroupBy, TranslationKey][] = [
  ["project", "shell.organize.project"],
  ["date", "shell.organize.date"],
  ["status", "shell.organize.status"],
  ["none", "shell.organize.none"],
];
const SORTS: [SidebarListSort, TranslationKey][] = [
  ["updated", "shell.organize.lastUpdated"],
  ["created", "shell.organize.dateCreated"],
  ["name", "shell.organize.name"],
  ["manual", "shell.organize.manualOrder"],
];
const SUBMENU = "unsloth-plus-menu sidebar-row-menu sidebar-menu w-44";

/** What stands in the menu of the chat list: how it is grouped and ordered, what it leaves out, and the
 *  way to the whole list. Everything here only changes this window's view. */
export function SidebarListMenu({ offsets, onNewSection, onOpen }: {
  offsets: { sideOffset: number; alignOffset: number };
  onNewSection: () => void;
  onOpen: (list: "chats" | "archived" | "projects") => void;
}) {
  const t = useT();
  const locale = useLocale();
  const state = useSidebarOrganizationStore();
  const { chatSort, activeDays } = state;
  const group: SidebarGroupBy = state.organizeBy === "project" ? "project" : state.rowGroup;
  const stayOpen = (event: Event) => event.preventDefault();
  const label = <K extends string>(options: [K, TranslationKey][], value: K) =>
    t(options.find(([key]) => key === value)?.[1] ?? "shell.organize.none");
  const submenu = (name: string, value: string, children: ReactNode) => (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger>
        <span className="shrink-0">{name}</span>
        <span className="min-w-0 flex-1 truncate text-right text-muted-foreground">{value}</span>
      </DropdownMenuSubTrigger>
      <DropdownMenuSubContent {...offsets} className={SUBMENU}>
        {children}
      </DropdownMenuSubContent>
    </DropdownMenuSub>
  );
  return (
    <>
      {submenu(
        t("shell.organize.groupBy"),
        label(GROUPS, group),
        <DropdownMenuRadioGroup value={group} onValueChange={(value) => state.setGroupBy(value as SidebarGroupBy)}>
          {GROUPS.map(([value, name]) => (
            <DropdownMenuRadioItem key={value} value={value} onSelect={stayOpen}>
              {t(name)}
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>,
      )}
      {submenu(
        t("shell.organize.sortBy"),
        label(SORTS, chatSort),
        <>
          <DropdownMenuRadioGroup value={chatSort} onValueChange={(value) => state.setChatSort(value as SidebarListSort)}>
            {SORTS.map(([value, name]) => (
              <DropdownMenuRadioItem key={value} value={value} onSelect={stayOpen}>
                {t(name)}
              </DropdownMenuRadioItem>
            ))}
          </DropdownMenuRadioGroup>
          {chatSort === "manual" ? null : (
            <>
              <DropdownMenuSeparator />
              <DropdownMenuRadioGroup
                value={String(state.sortReversed)}
                onValueChange={(value) => state.setListView({ sortReversed: value === "true" })}
              >
                <DropdownMenuRadioItem value="false" onSelect={stayOpen}>
                  {t(chatSort === "name" ? "shell.organize.aToZ" : "shell.organize.newestFirst")}
                </DropdownMenuRadioItem>
                <DropdownMenuRadioItem value="true" onSelect={stayOpen}>
                  {t(chatSort === "name" ? "shell.organize.zToA" : "shell.organize.oldestFirst")}
                </DropdownMenuRadioItem>
              </DropdownMenuRadioGroup>
            </>
          )}
        </>,
      )}
      {submenu(
        t("shell.organize.lastActivity"),
        activeDays ? daysText(locale, activeDays) : t("shell.organize.all"),
        <DropdownMenuRadioGroup
          value={String(activeDays)}
          onValueChange={(value) => state.setListView({ activeDays: Number(value) })}
        >
          {[...SIDEBAR_ACTIVE_DAYS, 0].map((days) => (
            <DropdownMenuRadioItem key={days} value={String(days)} onSelect={stayOpen}>
              {days ? daysText(locale, days) : t("shell.organize.all")}
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>,
      )}
      {submenu(
        t("shell.organize.show"),
        "",
        <>
          <DropdownMenuCheckboxItem
            checked={state.showDetails}
            onCheckedChange={(on) => state.setListView({ showDetails: on })}
            onSelect={stayOpen}
          >
            {t("shell.organize.secondLine")}
          </DropdownMenuCheckboxItem>
          <DropdownMenuCheckboxItem
            checked={!state.hideScheduled}
            onCheckedChange={(on) => state.setListView({ hideScheduled: !on })}
            onSelect={stayOpen}
          >
            {t("shell.organize.scheduledChats")}
          </DropdownMenuCheckboxItem>
          <DropdownMenuSeparator />
          <DropdownMenuCheckboxItem
            disabled={group !== "project"}
            checked={group === "project" && !state.hiddenSections.includes(PROJECTS_SECTION_KEY)}
            onCheckedChange={(on) => state.setSectionHidden(PROJECTS_SECTION_KEY, !on)}
            onSelect={stayOpen}
          >
            {t("shell.navigation.projects")}
          </DropdownMenuCheckboxItem>
          {state.customSections.map((section) => (
            <DropdownMenuCheckboxItem
              key={section.id}
              checked={!state.hiddenSections.includes(section.id)}
              onCheckedChange={(on) => state.setSectionHidden(section.id, !on)}
              onSelect={stayOpen}
            >
              <span className="min-w-0 truncate">{section.name}</span>
            </DropdownMenuCheckboxItem>
          ))}
        </>,
      )}
      <DropdownMenuSeparator />
      <DropdownMenuItem onSelect={onNewSection}>{t("shell.organize.newSection")}</DropdownMenuItem>
      <DropdownMenuItem disabled={!sidebarListChanged(state)} onSelect={state.resetListView}>
        {t("shell.organize.reset")}
      </DropdownMenuItem>
      <DropdownMenuSeparator />
      <DropdownMenuItem onSelect={() => onOpen("chats")}>{t("shell.organize.viewAll")}</DropdownMenuItem>
      <DropdownMenuItem onSelect={() => onOpen("projects")}>{t("shell.organize.viewProjects")}</DropdownMenuItem>
      <DropdownMenuItem onSelect={() => onOpen("archived")}>{t("shell.organize.viewArchived")}</DropdownMenuItem>
    </>
  );
}
