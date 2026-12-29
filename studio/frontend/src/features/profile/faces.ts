// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** Pixel faces for a profile, in `public/faces`; the server knows that folder (routes/settings.py). */
export const FACES = ["cat", "fox", "dog", "panda", "frog", "rabbit", "owl", "ghost", "robot", "astronaut"] as const;

export const facePath = (face: (typeof FACES)[number]): string => `faces/${face}.svg`;
