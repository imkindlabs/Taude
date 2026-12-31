// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Pure: the node tests load this file directly. The composer's submit handler does what each of them says. */

export const SLASH_COMMANDS = ["compact", "context", "rewind", "skills"] as const;
export type SlashCommand = (typeof SLASH_COMMANDS)[number];

/** Those that begin with what was typed after the slash. */
export function matchingCommands(query: string): SlashCommand[] {
  const typed = query.trim().toLowerCase();
  return SLASH_COMMANDS.filter((command) => command.startsWith(typed));
}

/** Exactly one of them and nothing else: Enter sends it instead of picking a row. */
export function isSlashCommand(text: string): boolean {
  const said = /^\/([a-z]+)\s*$/i.exec(text)?.[1]?.toLowerCase();
  return SLASH_COMMANDS.some((command) => command === said);
}
