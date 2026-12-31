// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// Constants, so a build drops the code behind an off switch. Must stay free of imports.

/** Upstream's pages for training, data recipes and exporting trained models. This app only runs models. */
export const TRAINING_ENABLED = false as boolean;

/** Sidebar rows of those pages. */
export const TRAINING_NAV_IDS: readonly string[] = ["train", "recipes", "export"];
/** Keyboard shortcuts and command-palette entries of those pages. */
export const TRAINING_SHORTCUT_IDS: readonly string[] = [
  "switchToTrain",
  "switchToRecipes",
  "switchToExport",
];
