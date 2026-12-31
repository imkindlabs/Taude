// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** The hours in which the mascot shows his evil side. */
export const isLateNight = (hour = new Date().getHours()): boolean => hour >= 23 || hour < 4;
