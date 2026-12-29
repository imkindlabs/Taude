// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { RewindResult } from "./rewind";

/** Marks the note among what a message can carry. The server knows it by the same name: turns.py. */
export const REWIND_NOTE = "rewind";
const NAMED = 12;

function list(files: readonly string[]): string {
  const rest = files.length - NAMED;
  return files.slice(0, NAMED).join(", ") + (rest > 0 ? ` and ${rest} more` : "");
}

/** What the model has to know about files that are not as the chat it reads left them, or null. */
export function rewindNote(result: RewindResult | null, kept: boolean): string | null {
  if (!result) return null;
  const changed = [...result.restored, ...result.deleted, ...result.recreated];
  const stuck = [...result.conflicts, ...result.untracked];
  const still = kept ? [...changed, ...stuck] : stuck;
  if (still.length === 0) return null;
  return (
    "[Note from the app, not from the user] The user went back to this point of the chat, and what came after it was " +
    `removed. ${kept ? "The files it changed were kept" : "Its file changes were undone, except in these files"}: ` +
    `${list(still)}. Look at them before you change them: some of the work may already be there.`
  );
}

/** What the model has to know when its file changes were undone while the chat stayed, or null. */
export function undoneNote(result: RewindResult): string | null {
  const changed = [...result.restored, ...result.deleted, ...result.recreated];
  if (changed.length === 0) return null;
  const stuck = [...result.conflicts, ...result.untracked];
  return (
    "[Note from the app, not from the user] The user undid your file changes. These files are as they were before: " +
    `${list(changed)}. ${stuck.length > 0 ? `These could not be undone: ${list(stuck)}. ` : ""}Read a file again before you change it.`
  );
}

/** The note a sent message carries, as the model reads it. */
export function carriedNote(message: { metadata?: unknown }): string | null {
  const custom = (message.metadata as { custom?: Record<string, unknown> } | undefined)?.custom;
  const note = custom?.quote as { text?: unknown; messageId?: unknown } | undefined;
  return note?.messageId === REWIND_NOTE && typeof note.text === "string" ? note.text : null;
}
