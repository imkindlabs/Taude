// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type FC, useSyncExternalStore } from "react";
import { useTauriUpdateController } from "@/hooks/tauri-update-context";
import { cn } from "@/lib/utils";

// Nobody is asked to update. A dot leads to the first page of Settings, and goes once its owner has seen the version there.
const KEY = "unsloth_update_seen";
const listeners = new Set<() => void>();
let seenNow: string | null = null;

function seen(): string | null {
  try {
    return localStorage.getItem(KEY) ?? seenNow;
  } catch {
    return seenNow;
  }
}

export function markUpdateSeen(version: string): void {
  seenNow = version;
  try {
    localStorage.setItem(KEY, version);
  } catch {
    // storage unavailable
  }
  for (const listener of listeners) listener();
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** The version that is out and that nobody here has looked at yet. */
export function useUnseenUpdate(): string | null {
  const version = useTauriUpdateController()?.info?.version ?? null;
  const known = useSyncExternalStore(subscribe, seen);
  return version === known ? null : version;
}

export const UpdateDot: FC<{ className?: string }> = ({ className }) => (
  <span
    aria-hidden={true}
    data-testid="update-dot"
    className={cn("pointer-events-none size-[calc(6px*var(--ui-space-scale,1))] shrink-0 rounded-full bg-switched-on", className)}
  />
);
