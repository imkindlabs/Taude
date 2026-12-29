// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

export const READ_TERMINAL_TOOL = "read_terminal";

/** How many lines a call asks for, as the server counts them (terminal_view.py). */
export function linesAsked(args: unknown): number {
  const lines = Number((args as { lines?: unknown } | null)?.lines ?? Number.NaN);
  return Number.isFinite(lines) ? Math.max(1, Math.min(Math.trunc(lines), 400)) : 80;
}
