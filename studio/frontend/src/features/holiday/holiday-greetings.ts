// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { BatAct } from "@/assets/bat";
import type { TranslationKey } from "@/i18n";
import type { HolidayPhase } from "./season.ts";

export type HolidayWelcome = {
  key: TranslationKey;
  name?: string;
  act: BatAct;
  holly?: boolean;
};

const HOLLY_CHANCE = 0.4;

type Line = [TranslationKey, TranslationKey | null, BatAct];

const LINES: Record<HolidayPhase, Line[]> = {
  christmas: [
    ["holiday.greeting.merry", "holiday.greeting.merryName", "done"],
    ["holiday.greeting.hoHoHo", null, "done"],
    ["holiday.greeting.unwrap", null, "done"],
    ["holiday.greeting.cozy", null, "idle"],
  ],
  winter: [
    ["holiday.greeting.letItSnow", null, "idle"],
    ["holiday.greeting.warmDrink", null, "idle"],
    ["holiday.greeting.snowDay", null, "done"],
    ["holiday.greeting.letItSnow", "holiday.greeting.helloName", "done"],
  ],
};

const pick = <T>(items: readonly T[]): T =>
  items[Math.floor(Math.random() * items.length)];

const NEW_YEAR: Line = [
  "holiday.greeting.newYear",
  "holiday.greeting.newYearName",
  "done",
];

export function isChristmasDay(now: Date): boolean {
  return now.getMonth() === 11 && now.getDate() >= 24 && now.getDate() <= 26;
}

export function isNewYearDay(now: Date): boolean {
  const m = now.getMonth();
  const d = now.getDate();
  return (m === 11 && d === 31) || (m === 0 && d === 1);
}

function fixedLine(phase: HolidayPhase, now: Date): Line | null {
  if (phase !== "christmas") {
    return null;
  }
  if (isChristmasDay(now)) {
    return LINES.christmas[0];
  }
  return isNewYearDay(now) ? NEW_YEAR : null;
}

export function buildHolidayWelcome(
  phase: HolidayPhase,
  name: string,
  now: Date = new Date(),
): HolidayWelcome {
  const [key, namedKey, act] = fixedLine(phase, now) ?? pick(LINES[phase]);
  const holly = phase === "christmas" && Math.random() < HOLLY_CHANCE;
  return name && namedKey
    ? { key: namedKey, name, act, holly }
    : { key, act, holly };
}
