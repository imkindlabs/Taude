// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

/** Announced on crossing, re-armed past REARM_MARGIN_GB. Absolute, since a percentage nags on
 * large disks. */

export const LOW_DISK_FREE_GB = 20;
export const CRITICAL_DISK_FREE_GB = 5;
export const REARM_MARGIN_GB = 5;

export type DiskPressure = "ok" | "low" | "critical";

export type DiskReading = {
  free_gb: number | null | undefined;
  total_gb: number | null | undefined;
};

export type LowDiskState = {
  notified: DiskPressure;
};

export const INITIAL_LOW_DISK_STATE: LowDiskState = { notified: "ok" };

const RANK: Record<DiskPressure, number> = { ok: 0, low: 1, critical: 2 };

const BY_RANK: DiskPressure[] = ["ok", "low", "critical"];

const THRESHOLD_GB: Record<DiskPressure, number> = {
  ok: Number.POSITIVE_INFINITY,
  low: LOW_DISK_FREE_GB,
  critical: CRITICAL_DISK_FREE_GB,
};

function isReadable(value: number | null | undefined): value is number {
  return typeof value === "number" && Number.isFinite(value) && value >= 0;
}

export function diskPressure(disk: DiskReading): DiskPressure | null {
  if (!isReadable(disk.free_gb) || !isReadable(disk.total_gb)) return null;
  // A zero total is psutil having failed, not a full disk.
  if (disk.total_gb <= 0) return null;
  if (disk.free_gb <= CRITICAL_DISK_FREE_GB) return "critical";
  if (disk.free_gb <= LOW_DISK_FREE_GB) return "low";
  return "ok";
}

export type LowDiskDecision = {
  state: LowDiskState;
  notify: Exclude<DiskPressure, "ok"> | null;
};

export function nextLowDiskNotice(
  state: LowDiskState,
  disk: DiskReading,
): LowDiskDecision {
  const pressure = diskPressure(disk);
  // An unreadable disk is not a recovery: leave the state unchanged.
  if (pressure === null) return { state, notify: null };
  if (pressure !== "ok" && RANK[pressure] > RANK[state.notified]) {
    return { state: { notified: pressure }, notify: pressure };
  }
  if (RANK[pressure] < RANK[state.notified]) {
    const forgotten = forgetRearmedLevels(
      state.notified,
      disk.free_gb as number,
    );
    if (forgotten !== state.notified) {
      return { state: { notified: forgotten }, notify: null };
    }
  }
  return { state, notify: null };
}

/** Instantaneous pressure would drop a level the disk has not cleared by its margin. */
function forgetRearmedLevels(
  notified: DiskPressure,
  free: number,
): DiskPressure {
  let level = notified;
  while (level !== "ok" && free >= THRESHOLD_GB[level] + REARM_MARGIN_GB) {
    level = BY_RANK[RANK[level] - 1];
  }
  return level;
}

/** Kept across restarts: a disk that stays nearly full is said once, not at every start. */
const NOTICED_KEY = "unsloth_low_disk_noticed";

function readNoticed(): LowDiskState {
  try {
    const level = localStorage.getItem(NOTICED_KEY) as DiskPressure;
    return BY_RANK.includes(level) ? { notified: level } : INITIAL_LOW_DISK_STATE;
  } catch {
    return INITIAL_LOW_DISK_STATE;
  }
}

function keepNoticed(state: LowDiskState): void {
  try {
    localStorage.setItem(NOTICED_KEY, state.notified);
  } catch {
    // Without storage it holds until the window closes.
  }
}

// Not per mount: reopening Settings must not re-warn.
let sessionState: LowDiskState | null = null;

export function observeDiskPressure(
  disk: DiskReading,
): Exclude<DiskPressure, "ok"> | null {
  const before = sessionState ?? readNoticed();
  const decision = nextLowDiskNotice(before, disk);
  sessionState = decision.state;
  if (decision.state !== before) keepNoticed(decision.state);
  return decision.notify;
}

/** What a new start of the app does. */
export function forgetLowDiskSession(): void {
  sessionState = null;
}

export function resetLowDiskNotices(): void {
  sessionState = INITIAL_LOW_DISK_STATE;
  keepNoticed(sessionState);
}
