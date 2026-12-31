// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { navItemOffered, useOptionalFeaturesStore } from "../stores/optional-features-store";
import {
  ChefHatIcon,
  DashboardCircleIcon,
  Download01Icon,
  DragDropVerticalIcon,
  FlimSlateIcon,
  ImageIcon,
  LibrariesIcon,
  MoreHorizontalIcon,
  PencilEdit02Icon,
  ApiIcon,
  Clock01Icon,
  AiTranslateIcon,
  MaskTheater02Icon,
  ActivityIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { ProjectIcon } from "@/lib/project-icon";
import { Reorder, useDragControls } from "motion/react";
import { Switch } from "@/components/ui/switch";
import { AiSpeechIcon, TestTubeOutlineIcon, AssistantIcon } from "@/lib/hugeicons-derived";
import { useT } from "@/i18n";
import type { TranslationKey } from "@/i18n";
import type { IconSvgElement } from "@hugeicons/react";
import type { SidebarNavItemPref } from "../stores/appearance-custom-store";
import { sidebarNavShown, useAppearanceCustomStore } from "../stores/appearance-custom-store";
import { useState } from "react";
import { SegmentedControl } from "@/components/segmented-control";
import { type WorkspaceMode, useWorkspaceModeStore } from "@/features/chat/stores/workspace-mode-store";

export const NAV_ITEM_META: Record<
  SidebarNavItemPref["id"],
  { icon: IconSvgElement; labelKey: TranslationKey }
> = {
  projects: { icon: ProjectIcon, labelKey: "shell.navigation.projects" },
  library: { icon: LibrariesIcon, labelKey: "shell.navigation.library" },
  hub: { icon: DashboardCircleIcon, labelKey: "shell.navigation.hub" },
  images: { icon: ImageIcon, labelKey: "shell.navigation.images" },
  train: { icon: TestTubeOutlineIcon, labelKey: "shell.navigation.train" },
  video: { icon: FlimSlateIcon, labelKey: "shell.navigation.video" },
  audio: { icon: AiSpeechIcon, labelKey: "shell.navigation.audio" },
  recipes: { icon: ChefHatIcon, labelKey: "shell.navigation.recipes" },
  export: { icon: Download01Icon, labelKey: "shell.navigation.export" },
  api: { icon: ApiIcon, labelKey: "shell.navigation.api" },
  tasks: { icon: Clock01Icon, labelKey: "shell.navigation.tasks" },
  translate: { icon: AiTranslateIcon, labelKey: "shell.navigation.translate" },
  characters: { icon: MaskTheater02Icon, labelKey: "shell.navigation.characters" },
  assistants: { icon: AssistantIcon, labelKey: "shell.navigation.assistants" },
  monitor: { icon: ActivityIcon, labelKey: "shell.navigation.monitor" },
};

function FixedRow({ icon, label }: { icon: IconSvgElement; label: string }) {
  return (
    <div className="flex h-9 items-center gap-2.5 rounded-md px-2 text-muted-foreground/70">
      {/* Spacer where the drag handle sits on movable rows. */}
      <span className="size-4" aria-hidden="true" />
      <HugeiconsIcon icon={icon} strokeWidth={1.75} className="ml-2 size-4" />
      <span className="text-ui-13">{label}</span>
    </div>
  );
}

/** The pages a sidebar can hold, and the two choices about each: shown or behind More, and where. */
export function useSidebarNavChoices() {
  const [side, setSide] = useState(() => useWorkspaceModeStore.getState().mode);
  const customization = useAppearanceCustomStore((s) => s.customization);
  const patch = useAppearanceCustomStore((s) => s.patch);
  const rolePlay = useOptionalFeaturesStore((s) => s.rolePlay);
  const { sidebarNav } = customization;
  const items = sidebarNav.filter((item) => navItemOffered(item.id, rolePlay));
  const shown = sidebarNavShown(customization, side);
  return {
    side,
    setSide,
    items,
    isShown: (item: SidebarNavItemPref) => shown.has(item.id),
    setShown: (id: SidebarNavItemPref["id"], next: boolean) =>
      patch(
        side === "code"
          ? { sidebarNavCode: next ? [...shown, id] : [...shown].filter((entry) => entry !== id) }
          : { sidebarNav: sidebarNav.map((entry) => (entry.id === id ? { ...entry, pinned: next } : entry)) },
      ),
    reorder: (ids: SidebarNavItemPref["id"][]) =>
      patch({
        // Rows not offered here keep their place at the end instead of being forgotten.
        sidebarNav: [
          ...ids.flatMap((id) => items.find((entry) => entry.id === id) ?? []),
          ...sidebarNav.filter((item) => !ids.includes(item.id)),
        ],
      }),
  };
}

/** Chat and Code have a sidebar each. */
export function SidebarSide({ side, onSide }: { side: WorkspaceMode; onSide: (side: WorkspaceMode) => void }) {
  const t = useT();
  return (
    <SegmentedControl
      value={side}
      onValueChange={onSide}
      ariaLabel={t("shell.workspaceSwitch.label")}
      options={[
        { value: "chat", label: t("shell.commandPalette.chat") },
        { value: "code", label: t("settings.code.title") },
      ]}
    />
  );
}

function MovableRow({
  item,
  pinned,
  onPinned,
}: {
  item: SidebarNavItemPref;
  pinned: boolean;
  onPinned: (next: boolean) => void;
}) {
  const t = useT();
  const controls = useDragControls();
  const meta = NAV_ITEM_META[item.id];
  return (
    <Reorder.Item
      value={item.id}
      dragListener={false}
      dragControls={controls}
      layout="position"
      whileDrag={{
        backgroundColor: "var(--popover)",
        boxShadow: "0 4px 16px rgb(0 0 0 / 0.18)",
        zIndex: 10,
      }}
      className="relative flex h-9 items-center gap-2.5 rounded-md px-2"
    >
      <button
        type="button"
        aria-label={t("settings.appearance.sidebarNav.dragToReorder")}
        onPointerDown={(e) => {
          e.preventDefault();
          controls.start(e);
        }}
        className="flex size-4 shrink-0 cursor-grab touch-none items-center justify-center text-muted-foreground active:cursor-grabbing"
      >
        <HugeiconsIcon
          icon={DragDropVerticalIcon}
          strokeWidth={1.75}
          className="size-4"
        />
      </button>
      <HugeiconsIcon
        icon={meta.icon}
        strokeWidth={1.75}
        className="ml-2 size-4 text-foreground/80"
      />
      <span className="text-ui-13 text-foreground">{t(meta.labelKey)}</span>
      <Switch
        className="ml-auto"
        aria-label={t("settings.appearance.sidebarNav.pinToSidebar", {
          name: t(meta.labelKey),
        })}
        checked={pinned}
        onCheckedChange={onPinned}
      />
    </Reorder.Item>
  );
}

/** A single unpinned row is hidden rather than given a More menu of one. */
export function SidebarNavCustomizer() {
  const t = useT();
  const { side, setSide, items, isShown, setShown, reorder } = useSidebarNavChoices();
  const unpinnedCount = items.filter((item) => !isShown(item)).length;
  return (
    <div className="flex flex-col rounded-2xl border border-border/70 p-2.5">
      <div className="pb-2">
        <SidebarSide side={side} onSide={setSide} />
      </div>
      <FixedRow
        icon={PencilEdit02Icon}
        label={t(side === "code" ? "shell.navigation.newSession" : "shell.navigation.newChat")}
      />
      <Reorder.Group
        axis="y"
        values={items.map((item) => item.id)}
        onReorder={reorder}
        className="flex flex-col"
      >
        {items.map((item) => (
          <MovableRow
            key={item.id}
            item={item}
            pinned={isShown(item)}
            onPinned={(next) => setShown(item.id, next)}
          />
        ))}
      </Reorder.Group>
      {unpinnedCount > 0 && (
        <>
          <div className="mx-2 my-1 border-t border-border/70" />
          <FixedRow
            icon={MoreHorizontalIcon}
            label={t("settings.appearance.sidebarNav.moreHolds", {
              count: String(unpinnedCount),
            })}
          />
        </>
      )}
    </div>
  );
}
