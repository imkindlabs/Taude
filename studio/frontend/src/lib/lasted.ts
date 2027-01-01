// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { InterpolationValues, TranslationKey } from "@/i18n";
import "@/i18n/en/surfaces";

/** "45s", then "3:36" and "1:04:10": of something that may still be counting. */
export function lasted(
  seconds: number,
  t: (key: TranslationKey, values?: InterpolationValues) => string,
): string {
  if (seconds < 60) return t("messageActions.secondsShort", { seconds });
  const two = (value: number) => String(value).padStart(2, "0");
  const minutes = Math.floor(seconds / 60);
  return minutes < 60
    ? `${minutes}:${two(seconds % 60)}`
    : `${Math.floor(minutes / 60)}:${two(minutes % 60)}:${two(seconds % 60)}`;
}
