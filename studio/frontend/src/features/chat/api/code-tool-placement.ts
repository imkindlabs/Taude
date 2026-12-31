// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

/** Files are made and changed on this computer, in the folder of the chat, whichever model is asked: that is
 *  where the person's files are, where the folder lock holds and where what was made can be opened. A provider's
 *  own `code_execution` works in a container far from all of that, so it is only for a model that cannot use
 *  this computer's tools. */

export interface CodeToolPlacementInput {
  /** codeToolsOn(): Code always, Chat unless it was switched off. */
  codeToolsEnabled: boolean;
  /** A coding project, which gets a terminal too. Chat makes and reads files. */
  codeWorkspace: boolean;
  /** This provider AND this model can use the tools of this computer. */
  supportsStudioTools: boolean;
  /** This provider AND this model expose the provider's own code sandbox. */
  hostedCodeExecutionForThisTurn: boolean;
}

export interface CodeToolNames {
  /** Run on this computer by the app's own tool loop. */
  local: string[];
  /** Run and billed by the provider. */
  hosted: string[];
}

export function localCodeTools(codeWorkspace: boolean): string[] {
  return codeWorkspace
    ? ["python", "terminal", "edit_file", "view_image"]
    : ["python", "edit_file", "view_image"];
}

export function selectCodeToolNames(input: CodeToolPlacementInput): CodeToolNames {
  if (!input.codeToolsEnabled) return { local: [], hosted: [] };
  if (input.supportsStudioTools) return { local: localCodeTools(input.codeWorkspace), hosted: [] };
  return { local: [], hosted: input.hostedCodeExecutionForThisTurn ? ["code_execution"] : [] };
}

export function selectedToolsRunInStudio(input: {
  toolsEnabled: boolean;
  codeToolsEnabled: boolean;
  mcpEnabledForChat: boolean;
  enabledMcpServers: number;
  deepResearchEnabled: boolean;
  external: boolean;
  supportsStudioTools: boolean;
}): boolean {
  if (input.external && !input.supportsStudioTools) return false;
  const mcpOn = input.mcpEnabledForChat && input.enabledMcpServers > 0;
  return mcpOn || input.toolsEnabled || input.deepResearchEnabled || input.codeToolsEnabled;
}
