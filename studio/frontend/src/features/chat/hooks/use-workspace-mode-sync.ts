// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect } from "react";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { isCodeProject, useWorkspaceModeStore } from "../stores/workspace-mode-store";
import { useChatProjects } from "./use-chat-projects";

/** Keeps the Chat / Code switch and the tool rules on the chat that is open. Mount once. */
export function useWorkspaceModeSync(): void {
  const activeProjectId = useChatRuntimeStore((s) => s.activeProjectId);
  const activeThreadId = useChatRuntimeStore((s) => s.activeThreadId);
  const { projects, hasLoaded } = useChatProjects();
  const known = activeProjectId === null || hasLoaded;
  const code =
    activeProjectId !== null &&
    isCodeProject(projects.find((project) => project.id === activeProjectId));

  useEffect(() => {
    if (!known) return;
    useChatRuntimeStore.setState({ codeWorkspace: code });
    const modes = useWorkspaceModeStore.getState();
    if (code && activeProjectId) {
      modes.setMode("code");
      modes.setLastCodeProjectId(activeProjectId);
    } else if (activeThreadId || activeProjectId) {
      // A blank chat keeps the side it was opened from.
      modes.setMode("chat");
    }
  }, [known, code, activeProjectId, activeThreadId]);
}
