// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { useBrowserStore } from "@/features/browser";
import { useIsTightForActivity } from "@/hooks/use-mobile";
import { create } from "zustand";
import { persist } from "zustand/middleware";
import { useChatRuntimeStore } from "./chat-runtime-store";
import { type WorkspaceMode, useWorkspaceModeStore } from "./workspace-mode-store";

export type ActivityPage = "work" | "details" | "files";

type ActivityColumn = {
  /** What the person last chose on each side, null until they have. */
  choice: Record<WorkspaceMode, boolean | null>;
  page: ActivityPage;
};

export const useActivitySidebar = create<ActivityColumn>()(
  persist(
    (): ActivityColumn => ({ choice: { chat: null, code: null }, page: "work" }),
    { name: "taude_activity_column", partialize: ({ choice }) => ({ choice }) },
  ),
);

export function chooseActivity(open: boolean): void {
  const { mode } = useWorkspaceModeStore.getState();
  useActivitySidebar.setState(({ choice }) => ({ choice: { ...choice, [mode]: open }, page: "work" }));
}

/** In Code it opens by itself with the first step, until the person has chosen. */
export function useActivityOpen(hasSteps: boolean): boolean {
  const mode = useWorkspaceModeStore((state) => state.mode);
  const choice = useActivitySidebar((state) => state.choice[mode]);
  return choice ?? (mode === "code" && hasSteps);
}

export function useActivitySidebarFits(): boolean {
  const tight = useIsTightForActivity();
  const settings = useChatRuntimeStore((state) => state.settingsPanelOpen);
  const panel = useBrowserStore((state) => state.open);
  return !(tight || settings || panel);
}
