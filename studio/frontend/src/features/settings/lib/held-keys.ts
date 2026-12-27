// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { ShortcutBinding } from "./keyboard-shortcuts";

export type Held = Pick<KeyboardEvent, "ctrlKey" | "metaKey" | "altKey" | "shiftKey">;

/** Whether exactly the keys a shortcut starts with are down. */
export function holdsModifiers(binding: ShortcutBinding, held: Held, mac: boolean): boolean {
  const ctrl = binding.ctrl || (!mac && binding.mod);
  const meta = mac && binding.mod;
  if (!ctrl && !meta && !binding.alt) return false;
  return (
    held.ctrlKey === Boolean(ctrl) &&
    held.metaKey === Boolean(meta) &&
    held.altKey === Boolean(binding.alt) &&
    held.shiftKey === Boolean(binding.shift)
  );
}
