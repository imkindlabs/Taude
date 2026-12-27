// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import {
  SHORTCUT_SLOTS,
  type ShortcutId,
  formatCode,
  isMacPlatform,
  parseBinding,
} from "@/features/settings/lib/keyboard-shortcuts";
import { type Held, holdsModifiers } from "@/features/settings/lib/held-keys";
import { resolveBinding, useKeyboardShortcutsStore } from "@/features/settings/stores/keyboard-shortcuts-store";
import { useEffect, useState } from "react";

export const CHAT_SLOTS = [1, 2, 3, 4, 5, 6, 7, 8, 9] as const;

/** Long enough that a quick Ctrl+C shows nothing. */
const HELD_MS = 350;

function keysFor(held: Held): ReadonlyMap<number, string> | null {
  const { overrides } = useKeyboardShortcutsStore.getState();
  const mac = isMacPlatform();
  const keys = new Map<number, string>();
  for (const slot of CHAT_SLOTS) {
    for (const place of SHORTCUT_SLOTS) {
      const binding = parseBinding(resolveBinding(overrides, `goToRecentChat${slot}` as ShortcutId, place));
      if (binding && holdsModifiers(binding, held, mac)) keys.set(slot, formatCode(binding.code, mac));
    }
  }
  return keys.size > 0 ? keys : null;
}

const MODIFIERS = new Set(["Control", "Meta", "Alt", "Shift"]);

/** While the keys of "Go to chat 1" to "9" are held down: which key opens which chat of the sidebar. */
export function useHeldChatKeys(): ReadonlyMap<number, string> | null {
  const [keys, setKeys] = useState<ReadonlyMap<number, string> | null>(null);
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const drop = () => {
      clearTimeout(timer);
      setKeys(null);
    };
    const down = (event: KeyboardEvent) => {
      if (!MODIFIERS.has(event.key)) return drop();
      if (event.repeat) return;
      drop();
      const held = { ctrlKey: event.ctrlKey, metaKey: event.metaKey, altKey: event.altKey, shiftKey: event.shiftKey };
      timer = setTimeout(() => setKeys(keysFor(held)), HELD_MS);
    };
    window.addEventListener("keydown", down, true);
    window.addEventListener("keyup", drop, true);
    window.addEventListener("pointerdown", drop, true);
    window.addEventListener("wheel", drop, { capture: true, passive: true });
    window.addEventListener("blur", drop);
    return () => {
      clearTimeout(timer);
      window.removeEventListener("keydown", down, true);
      window.removeEventListener("keyup", drop, true);
      window.removeEventListener("pointerdown", drop, true);
      window.removeEventListener("wheel", drop, true);
      window.removeEventListener("blur", drop);
    };
  }, []);
  return keys;
}
