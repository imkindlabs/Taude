// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** What goes out when the box is empty, for the modes whose button already says what to do. */
export const WORDLESS_PROMPTS = {
  upscale: "sharp, highly detailed, crisp textures, clean edges",
  extend: "the same scene continues beyond its edges, seamless, with matching light, colors and detail",
} as const;

/** The words somebody typed, and nothing for those the app sent in their place. */
export function typedPrompt(prompt: string): string {
  return Object.values<string>(WORDLESS_PROMPTS).includes(prompt) ? "" : prompt;
}
