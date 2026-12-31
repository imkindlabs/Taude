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

const SEEN = "taude_chat_makes_files";
const SWITCH = "unsloth_chat_code_tools_enabled";

/** Chat did not make files at first, and what is now the switch for that was kept as off without anybody having
 *  chosen it. Forgotten once, so that it starts as it does for everybody. */
export function forgetOldSwitch(kept: Storage): void {
  if (kept.getItem(SEEN) !== null) return;
  kept.setItem(SEEN, "1");
  for (const key of Object.keys(kept)) {
    if (key.endsWith(SWITCH)) kept.removeItem(key);
    if (key.endsWith("unsloth_chat_pills_by_model")) {
      const without = JSON.stringify(JSON.parse(kept.getItem(key) ?? "{}"), (name, value) =>
        name === "codeToolsEnabled" ? undefined : value,
      );
      kept.setItem(key, without);
    }
  }
}

try {
  carryOver(localStorage);
  forgetOldSwitch(localStorage);
} catch {
  // Storage is blocked or full: then it starts with the usual settings.
}
