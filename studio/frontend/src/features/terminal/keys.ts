// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

type Key = Pick<KeyboardEvent, "ctrlKey" | "metaKey" | "altKey" | "shiftKey" | "code">;

/**
 * Who a key belongs to while the terminal has the cursor. Nearly all are the shell's, Ctrl+K and Ctrl+B
 * included; Taude keeps the one that opens this tab and those of the side panel. With text marked Ctrl+C
 * copies, as in Windows' own terminal, and pasting is left to the page.
 */
export function keyIsTheShells(key: Key, marked: boolean): "shell" | "app" | "copy" | "paste" {
  if (key.ctrlKey && !key.altKey && !key.metaKey) {
    if (key.code === "Backquote") return "app";
    if (key.code === "KeyC" && (marked || key.shiftKey)) return marked ? "copy" : "shell";
    if (key.code === "KeyV") return "paste";
  }
  // On a Mac Cmd never reaches a shell.
  if (key.metaKey && !key.ctrlKey) {
    if (key.code === "KeyC" && marked) return "copy";
    return key.code === "KeyV" || key.code === "KeyC" ? "paste" : "app";
  }
  return "shell";
}
