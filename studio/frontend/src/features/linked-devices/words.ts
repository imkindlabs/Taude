// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { InterpolationValues, Locale, TranslationKey } from "@/i18n";
import "../../i18n/en/surfaces.ts";
import { formatRelativeTime } from "../../i18n/relative-time.ts";
import type { Level, LinkedDevice } from "./api";

type Translate = (key: TranslationKey, values?: InterpolationValues) => string;

export const LEVELS = [
  { id: "watch", name: "computers.devices.levels.watch", text: "computers.devices.levels.watchText" },
  { id: "chat", name: "computers.devices.levels.chat", text: "computers.devices.levels.chatText" },
  { id: "full", name: "computers.devices.levels.full", text: "computers.devices.levels.fullText" },
] as const satisfies readonly { id: Level; name: TranslationKey; text: TranslationKey }[];

const MINUTE = 60_000;

export function seenText(
  device: Pick<LinkedDevice, "lastSeenAt" | "lastRoute">,
  now: number,
  t: Translate,
  locale: Locale,
): string {
  if (!device.lastSeenAt) return t("computers.devices.seen.never");
  const minutes = Math.floor(Math.max(0, now - device.lastSeenAt) / MINUTE);
  const when =
    minutes < 2
      ? t("computers.devices.seen.now")
      : minutes < 60
        ? formatRelativeTime(locale, -minutes, "minute")
        : minutes < 60 * 24
          ? formatRelativeTime(locale, -Math.floor(minutes / 60), "hour")
          : formatRelativeTime(locale, -Math.floor(minutes / 1440), "day");
  return t(device.lastRoute === "away" ? "computers.devices.seen.away" : "computers.devices.seen.wifi", { when });
}

export function timeLeft(seconds: number): string {
  const left = Math.max(0, Math.ceil(seconds));
  return `${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}`;
}
