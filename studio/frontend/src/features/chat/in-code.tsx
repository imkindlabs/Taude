// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { ReactNode } from "react";
import { InCodeContext } from "./chat-project-scope";
import { useChatProjects } from "./hooks/use-chat-projects";
import { isCodeProject } from "./stores/workspace-mode-store";

/** In Code an answer counts the lines it changed; in Chat it shows the files it made, whichever folder they lie in.
 * Apart from the runtime: the project list changes with every message, and only this may render for it. */
export function InCodeProvider({ projectId, children }: { projectId?: string | null; children: ReactNode }) {
  const { projects } = useChatProjects();
  const inCode = projects.some((project) => project.id === projectId && isCodeProject(project));
  return <InCodeContext.Provider value={inCode}>{children}</InCodeContext.Provider>;
}
