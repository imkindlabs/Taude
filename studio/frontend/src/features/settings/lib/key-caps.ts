// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** "Ctrl+Alt+Enter" and "⌥⌘↩" as single keys. */
export function keyCaps(label: string): string[] {
  const keys = label.includes("+") ? label.split(/\+(?=.)/) : (label.match(/[⌃⌥⇧⌘]|[^⌃⌥⇧⌘]+/g) ?? []);
  return keys.map((key) => (key === "Enter" || key === "↩" ? "↵" : key));
}
