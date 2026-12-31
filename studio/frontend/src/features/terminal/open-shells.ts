// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { Shell } from "./shells";

/** Apart from the terminal itself: who only asks which shells there are must not load it. By folder. */
export const shells = new Map<string, Shell>();
