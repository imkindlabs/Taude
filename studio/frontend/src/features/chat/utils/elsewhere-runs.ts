// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export type RunStanding = "working" | "approval";

/** The server's runs less those this window follows, or followed when it asked: about its own runs
 *  the window knows more, and an answer that just ended here must not look busy until the next look. */
export function elsewhere(
  runs: Readonly<Record<string, RunStanding>>,
  ranHere: Readonly<Record<string, boolean>>,
  runsHere: Readonly<Record<string, boolean>>,
): Record<string, RunStanding> {
  return Object.fromEntries(Object.entries(runs).filter(([id]) => !ranHere[id] && !runsHere[id]));
}
