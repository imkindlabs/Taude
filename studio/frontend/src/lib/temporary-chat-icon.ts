// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { IconSvgElement } from "@hugeicons/react";

const line = (d: string, key: string) =>
  ["path", { d, stroke: "currentColor", strokeLinecap: "round", strokeLinejoin: "round", key }] as const;

/** A bat, who comes out when nobody sees him: this chat is off the record. */
export const TemporaryChatIcon = [
  line("M9.2 8.2L8.6 4.6L10.8 6.5H13.2L15.4 4.6L14.8 8.2", "0"),
  line("M9.2 8.2C6.4 7 4 7.4 2 9.4C3.7 9.9 4.6 11.1 4.7 12.9C6.4 12.3 7.7 12.9 8.5 14.5C9.8 14.2 11.1 15.1 12 18.2C12.9 15.1 14.2 14.2 15.5 14.5C16.3 12.9 17.6 12.3 19.3 12.9C19.4 11.1 20.3 9.9 22 9.4C20 7.4 17.6 7 14.8 8.2", "1"),
] as unknown as IconSvgElement;
