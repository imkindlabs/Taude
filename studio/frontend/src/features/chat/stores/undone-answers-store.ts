// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { persist } from "zustand/middleware";

interface UndoneAnswer {
  /** The turn that takes the files the other way next time. */
  next: string;
  undone: boolean;
}

/** Older ones are forgotten: only the last answer of a chat can still be put back and forth. */
const KEPT = 100;

/** Answers whose file changes were undone (or put back), by the message that asked for them. */
export const useUndoneAnswers = create<{
  byTurn: Record<string, UndoneAnswer>;
  set: (turn: string, answer: UndoneAnswer) => void;
}>()(
  persist(
    (set) => ({
      byTurn: {},
      set: (turn, answer) =>
        set(({ byTurn }) => {
          const others = Object.entries(byTurn).filter(([other]) => other !== turn);
          return { byTurn: Object.fromEntries([...others.slice(1 - KEPT), [turn, answer]]) };
        }),
    }),
    { name: "bleep_undone_answers" },
  ),
);
