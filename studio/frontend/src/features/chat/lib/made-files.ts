// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import {
  MEDIA_CHAT_TOOLS,
  type SandboxFile,
  editedSandboxReceiptPath,
  hasCreatedFiles,
} from "../../../components/assistant-ui/sandbox-files.ts";

/** `made`: the call that wrote the file last. `picture`: drawn to be looked at in the answer itself. */
export type MadeFile = SandboxFile & { sessionId: string; made: string; picture: boolean };

type Part = { type: string; text?: string; toolName?: string; toolCallId?: string; result?: unknown };
type Written = { text?: unknown; sessionId: string; files: SandboxFile[]; images?: unknown };

/** What an answer leaves in the chat's folder, each file once and the last touched at the end. A picture the
 *  model has put into its text is not shown again. */
export function madeFiles(parts: readonly Part[], session: string): MadeFile[] {
  const files = new Map<string, MadeFile>();
  const put = (file: SandboxFile, sessionId: string, made = "", picture = false) => {
    files.delete(file.name);
    files.set(file.name, { ...file, sessionId, made, picture });
  };
  for (const { type, toolName = "", toolCallId, result } of parts) {
    if (type !== "tool-call" || MEDIA_CHAT_TOOLS.has(toolName)) continue;
    if (hasCreatedFiles(toolName, result)) {
      const { files: written, sessionId, images } = result as Written;
      const drawn = new Set(Array.isArray(images) ? images : []);
      for (const file of written) put(file, sessionId, toolCallId, drawn.has(file.name));
      continue;
    }
    const own = result as { text?: unknown; sessionId?: unknown } | string | null | undefined;
    const receipt = typeof own === "string" ? own : own?.text;
    const edited = editedSandboxReceiptPath(toolName, receipt)?.replace(/^\.\//, "");
    const at = typeof own === "object" && typeof own?.sessionId === "string" ? own.sessionId : session;
    if (edited && at) put({ name: edited, size: null }, at, toolCallId);
  }
  const text = parts.map((part) => (part.type === "text" ? part.text : "")).join("\n");
  return [...files.values()].filter(({ name, picture }) => !(picture && text.includes(`${name})`)));
}
