// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

const listeners = new Set<() => void>();

/** Says that the computer this window works on did not answer a request. */
export function onFarTrouble(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function noteFarTrouble(): void {
  for (const listener of listeners) listener();
}
