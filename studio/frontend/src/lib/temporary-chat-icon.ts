// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { IconSvgElement } from "@hugeicons/react";

const line = (d: string, key: string) =>
  ["path", { d, stroke: "currentColor", strokeLinecap: "round", strokeLinejoin: "round", key }] as const;

const block = (x: number, y: number, width: number, height: number, rx: number, key: string) =>
  ["rect", { x, y, width, height, rx, fill: "currentColor", stroke: "none", key }] as const;

/** The mascot with a censor bar over his mouth: this chat is off the record. */
export const TemporaryChatIcon = [
  line("M4 11.6V7C4 5.34 5.34 4 7 4H17C18.66 4 20 5.34 20 7V11.6", "0"),
  line("M4.4 19C4.9 20.2 5.9 20.75 7 20.75H17C18.1 20.75 19.1 20.2 19.6 19", "1"),
  block(7.5, 7.6, 2.4, 2.8, 0.4, "2"),
  block(14.1, 7.6, 2.4, 2.8, 0.4, "3"),
  block(1.5, 13.2, 21, 4.2, 0.6, "4"),
] as unknown as IconSvgElement;
