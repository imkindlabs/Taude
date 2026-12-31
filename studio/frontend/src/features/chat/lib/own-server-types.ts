// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Connections to a server the user runs, not a company's. */
export const OWN_SERVER_TYPES: ReadonlySet<string> = new Set(["llama_cpp", "vllm", "sglang", "ollama", "custom"]);

/** The model a new chat starts on when none was ever picked: the one model on the user's own server.
 *  Several, or only a company's, stays the user's choice. */
export function onlyOwnServerModel(
  options: ReadonlyArray<{ id: string; providerType?: string | null }>,
): string | null {
  const own = options.filter((option) => OWN_SERVER_TYPES.has(option.providerType ?? ""));
  return own.length === 1 ? (own[0]?.id ?? null) : null;
}
