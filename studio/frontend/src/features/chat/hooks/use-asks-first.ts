// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useChatProjectScope } from "../chat-project-scope";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { useChatProjects } from "./use-chat-projects";

/** Whether the model can reach something of the person's own, so that it matters when it asks. A chat's own
 *  folder holds nothing but what was made in it. Where this says no, permissionHere uses no choice either. */
export function useAsksFirst(): boolean {
  const scope = useChatProjectScope();
  const { projects } = useChatProjects();
  const connectors = useChatRuntimeStore((state) => state.mcpEnabledForChat);
  const code = useChatRuntimeStore((state) => state.codeWorkspace);
  const granted = useChatRuntimeStore((state) => state.chatFullAccessPreviousMode !== null);
  return code || granted || connectors || projects.some(({ id, workingFolder }) => id === scope && Boolean(workingFolder));
}
