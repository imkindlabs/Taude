// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

interface Part {
  type: string;
  text?: string;
}

/** What a model said after its last tool call, and what it thought before saying it. */
export function lastWords(parts: readonly Part[]): { reply: string; thought: string } {
  const after = parts.slice(parts.map((part) => part.type).lastIndexOf("tool-call") + 1);
  const said = (type: string) =>
    after
      .filter((part) => part.type === type)
      .map((part) => part.text ?? "")
      .join("\n")
      .trim();
  return { reply: said("text"), thought: said("reasoning") };
}
