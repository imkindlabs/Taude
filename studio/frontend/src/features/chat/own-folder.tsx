// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { ReactNode } from "react";
import { OwnFolderContext } from "./chat-project-scope";
import { useChatProjects } from "./hooks/use-chat-projects";

/** Apart from the runtime: the project list changes with every message, and only this may render for it. */
export function OwnFolderProvider({ projectId, children }: { projectId?: string | null; children: ReactNode }) {
  const { projects } = useChatProjects();
  const own = projects.some(({ id, workingFolder }) => id === projectId && Boolean(workingFolder));
  return <OwnFolderContext.Provider value={own}>{children}</OwnFolderContext.Provider>;
}
