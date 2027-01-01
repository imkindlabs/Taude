// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Some models send only the titles of their thoughts, and some services join them without a break:
 *  "**Reading the file****Reading the file****Fixing the bug**". Each gets its own line, and one that
 *  only says the one before it again is left out. */
export function separateTitles(text: string): string {
  if (!text.startsWith("**") || !text.includes("**", 2)) return text;
  const blocks = text.replace(/(?<=[^\s*])\*{4}(?=[^\s*])/g, "**\n\n**").split(/\n{2,}/);
  return blocks.filter((block, at) => at === 0 || block !== blocks[at - 1] || !/^\*\*[^*]+\*\*$/.test(block)).join("\n\n");
}
