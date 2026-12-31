// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useMemo } from "react";
import { create } from "zustand";
import { persist } from "zustand/middleware";
import type { ProjectRecord } from "../types";

/** Chat talks, searches, and reads and makes files. Code works on the project in one folder, with a terminal and git. */
export type WorkspaceMode = "chat" | "code";

type Place = Record<string, unknown>;

interface WorkspaceModeState {
  mode: WorkspaceMode;
  /** Where each side was left, so switching back returns to the same chat. */
  places: Partial<Record<WorkspaceMode, Place>>;
  /** The folder a new coding session starts in. */
  lastCodeProjectId: string | null;
  setMode: (mode: WorkspaceMode) => void;
  leave: (mode: WorkspaceMode, place: Place) => void;
  setLastCodeProjectId: (id: string) => void;
}

export const useWorkspaceModeStore = create<WorkspaceModeState>()(
  persist(
    (set) => ({
      mode: "chat",
      places: {},
      lastCodeProjectId: null,
      setMode: (mode) => set((s) => (s.mode === mode ? s : { mode })),
      leave: (mode, place) => set((s) => ({ places: { ...s.places, [mode]: place } })),
      setLastCodeProjectId: (lastCodeProjectId) =>
        set((s) => (s.lastCodeProjectId === lastCodeProjectId ? s : { lastCodeProjectId })),
    }),
    { name: "taude_workspace_mode", version: 1 },
  ),
);

export function isCodeProject(project: Pick<ProjectRecord, "side"> | null | undefined): boolean {
  return project?.side === "code";
}

/** The projects of the side that is open: a list that mixed them would carry somebody over to the other. */
export function useOwnSide(projects: readonly ProjectRecord[]): ProjectRecord[] {
  const code = useWorkspaceModeStore((state) => state.mode === "code");
  return useMemo(() => projects.filter((project) => isCodeProject(project) === code), [projects, code]);
}

/** The side a chat address belongs to, or null for a blank chat, which fits either. The switch can
 *  be clicked before the page has caught up with it, so the address decides, not the switch.
 *  `projectOfThread` answers null for a chat in no project and undefined for one it does not know. */
export function placeSide(
  place: Place,
  isCodeProjectId: (id: string) => boolean,
  projectOfThread: (id: string) => string | null | undefined,
): WorkspaceMode | null {
  const thread = typeof place.thread === "string" ? place.thread : null;
  const project =
    typeof place.project === "string" ? place.project : thread ? projectOfThread(thread) : undefined;
  if (project) return isCodeProjectId(project) ? "code" : "chat";
  return project === null ? "chat" : null;
}
