// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";

interface ProjectSettingsDialogState {
  projectId: string | null;
  showFolder: boolean;
  /** Opened to write the instructions, so the cursor goes there and not to the name. */
  writeInstructions?: boolean;
}

export const useProjectSettingsDialogStore = create<ProjectSettingsDialogState>(() => ({
  projectId: null,
  showFolder: false,
}));

export function openProjectSettings(projectId: string, showFolder = false): void {
  useProjectSettingsDialogStore.setState({ projectId, showFolder, writeInstructions: false });
}

export function openProjectInstructions(projectId: string): void {
  useProjectSettingsDialogStore.setState({ projectId, showFolder: false, writeInstructions: true });
}

export function closeProjectSettings(): void {
  useProjectSettingsDialogStore.setState({ projectId: null, showFolder: false, writeInstructions: false });
}
