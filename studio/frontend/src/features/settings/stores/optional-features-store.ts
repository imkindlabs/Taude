// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { persist } from "zustand/middleware";
import { TRAINING_ENABLED, TRAINING_NAV_IDS } from "../../../config/features.ts";

interface OptionalFeaturesState {
  /** Role-play characters: the Characters page and its menu entries. */
  rolePlay: boolean;
  setRolePlay: (value: boolean) => void;
}

export const useOptionalFeaturesStore = create<OptionalFeaturesState>()(
  persist(
    (set) => ({
      rolePlay: false,
      setRolePlay: (rolePlay) => set({ rolePlay }),
    }),
    { name: "taude_optional_features", version: 1 },
  ),
);

/** Whether a sidebar page exists at all, before the user's own order and pins apply. */
export function navItemOffered(id: string, rolePlay: boolean): boolean {
  if (id === "characters") return rolePlay;
  return TRAINING_ENABLED || !TRAINING_NAV_IDS.includes(id);
}
