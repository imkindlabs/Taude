// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

const LONGEST = 200;

/** The first line of an answer that says something, without its marks, for a list. Code is no line to read. */
export function firstLine(text: string): string {
  let inCode = false;
  for (const raw of text.split("\n")) {
    const line = raw.trim();
    if (line.startsWith("```")) {
      inCode = !inCode;
      continue;
    }
    if (inCode || !/[\p{L}\p{N}]/u.test(line)) continue;
    return line
      .replace(/^(?:#{1,6}|[-*+>]|\d+[.)])\s+/, "")
      .replace(/!?\[([^\]]*)\]\([^)]*\)/g, "$1")
      .replace(/\*\*|__|`/g, "")
      .slice(0, LONGEST);
  }
  return "";
}
