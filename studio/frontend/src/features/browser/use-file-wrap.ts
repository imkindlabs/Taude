// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useAppearanceCustomStore } from "@/features/settings";
import type { FileViewState } from "./store";

/** Whether this file's long lines wrap: as chosen for it, else as Appearance > Code has it. */
export function useFileWrap(view: FileViewState): boolean {
  const usual = useAppearanceCustomStore((state) => state.customization.codeWordWrap);
  return view.wrap ?? usual;
}
