// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/**
 * What the bat can do. "idle" looks around, "work" types on a laptop, "think" hangs and swings, "oops" hides and
 * peeks out, "sleep" hangs asleep, "nap" wakes from it and tumbles down, "flip" turns him to his other side. "wake",
 * "call", "heard" and "lost" are the phone's pull to refresh, hanging.
 */
export type BatAct = "idle" | "work" | "think" | "done" | "oops" | "sleep" | "nap" | "fly" | "flip" | "wake" | "call" | "heard" | "lost";
/** x, y, width, height and the number of the colour, in blocks from the top left of the stage. */
export type Block = [x: number, y: number, width: number, height: number, colour: number];

export const ACTS: BatAct[];
export const STAGE: { width: number; height: number; floor: number; fps: number };
export const TALL: number;
export function blocks(act: BatAct, seconds: number, evil?: boolean): Block[];
export function palette(dark: boolean): string[];
export function lengthOf(act: BatAct): number;
export function baseOf(act: BatAct): number;
export function stillOf(act: BatAct): number;
