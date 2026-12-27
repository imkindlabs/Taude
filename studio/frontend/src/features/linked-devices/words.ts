// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { Level, LinkedDevice } from "./api";

export const LEVELS: { id: Level; name: string; text: string }[] = [
  { id: "watch", name: "Look", text: "Read chats and watch the model work." },
  { id: "chat", name: "Chat", text: "Also write messages and answer the model's questions." },
  { id: "full", name: "Everything", text: "Also start and stop models, commit, push and open the websites you are building." },
];

const MINUTE = 60_000;

export function seenText(device: Pick<LinkedDevice, "lastSeenAt" | "lastRoute">, now: number): string {
  if (!device.lastSeenAt) return "Not used yet";
  const minutes = Math.floor(Math.max(0, now - device.lastSeenAt) / MINUTE);
  const where = device.lastRoute === "away" ? "from away" : "on this Wi-Fi";
  if (minutes < 2) return `Here now, ${where}`;
  const [count, unit] =
    minutes < 60
      ? [minutes, "minute"]
      : minutes < 60 * 24
        ? [Math.floor(minutes / 60), "hour"]
        : [Math.floor(minutes / 1440), "day"];
  return `${count} ${unit}${count === 1 ? "" : "s"} ago, ${where}`;
}

export function timeLeft(seconds: number): string {
  const left = Math.max(0, Math.ceil(seconds));
  return `${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}`;
}
