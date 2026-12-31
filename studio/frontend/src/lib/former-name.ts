// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** The app was called Bleep before its first release. What that one kept in this window goes on under the new
 *  name. Imported before anything that reads it. */
export function carryOver(kept: Storage): void {
  for (const key of Object.keys(kept)) {
    // Another computer's things have its id in front.
    const now = key.replace(/(^|\W)bleep(?=[_.:])/, "$1taude");
    if (now === key) continue;
    if (kept.getItem(now) === null) kept.setItem(now, kept.getItem(key) ?? "");
    kept.removeItem(key);
  }
}

try {
  carryOver(localStorage);
} catch {
  // Storage is blocked or full: then it starts with the usual settings.
}
