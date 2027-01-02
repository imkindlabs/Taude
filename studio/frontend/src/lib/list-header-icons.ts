// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { IconSvgElement } from "@hugeicons/react";

// The two signs over a list in the sidebar. They are drawn as a pair: the same height, the same line, the same middle.
// At 18px with a line of 2 every edge lies on a whole pixel of a 2x screen.
const line = { stroke: "currentColor", strokeLinecap: "round", strokeLinejoin: "round", strokeWidth: "2" } as const;

/** Group, sort and filter. */
export const ListFilterIcon: IconSvgElement = [
  ["path", { d: "M2.333 4.333H21.667", ...line, key: "0" }],
  ["path", { d: "M5.667 12.333H18.333", ...line, key: "1" }],
  ["path", { d: "M9 20.333H15", ...line, key: "2" }],
];

export const ListAddIcon: IconSvgElement = [
  ["path", { d: "M12.333 3V21.667", ...line, key: "0" }],
  ["path", { d: "M3 12.333H21.667", ...line, key: "1" }],
];
