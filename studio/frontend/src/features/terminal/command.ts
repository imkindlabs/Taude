// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

const SHELLS = new Set("bash sh shell zsh fish powershell pwsh ps1 cmd bat batch console terminal shellscript".split(" "));
const REMARK = /^\s*(#|::|rem\s)/i;
const PROMPT = /^(\$|PS [^>]*>|[A-Z]:\\[^>]*>|>)\s+/;
/** Keys instead of letters, and marks that make a line read differently from what it is. */
const UNSEEN = /[\p{Cc}\p{Cf}\u2028\u2029]/u;
const LONGEST = 2000;

/** The one command of a code block, or null: several lines would run one after another as they are put in. */
export function oneCommand(language: string | null, source: string): string | null {
  if (!language || !SHELLS.has(language.toLowerCase())) return null;
  const lines = source.split(/\r?\n/).filter((line) => line.trim() && !REMARK.test(line));
  if (lines.length !== 1) return null;
  const command = lines[0].trim().replace(PROMPT, "");
  return !command || command.length > LONGEST || UNSEEN.test(command) ? null : command;
}
