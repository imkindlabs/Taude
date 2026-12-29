// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { farComputer, forgetKept, workOn } from "@/lib/far-computer";
import { type Age, type Computer, type ComputerState, computerState, listComputers, removeComputer } from "./api";

interface ComputersStore {
  /** null until it was asked for once. */
  computers: Computer[] | null;
  /** What this computer is called. */
  name: string;
  states: Record<string, ComputerState | undefined>;
  /** Known for those that answered. */
  ages: Record<string, Age | null | undefined>;
  adding: boolean;
  setAdding: (adding: boolean) => void;
  /** The one whose Bleep is about to be updated from here. */
  updating: Computer | null;
  setUpdating: (updating: Computer | null) => void;
  refresh: () => Promise<Computer[]>;
}

export const useComputersStore = create<ComputersStore>((set) => ({
  computers: null,
  name: "",
  states: {},
  ages: {},
  adding: false,
  setAdding: (adding) => set({ adding }),
  updating: null,
  setUpdating: (updating) => set({ updating }),
  refresh: async () => {
    const told = await listComputers();
    set(told);
    return told.computers;
  },
}));

export async function refreshComputers(): Promise<void> {
  await useComputersStore.getState().refresh();
}

/** The list, and then for each one whether it answers. A slow one does not hold up the others. */
export async function lookAtComputers(): Promise<void> {
  await refreshComputers().catch(() => undefined);
  for (const { id } of useComputersStore.getState().computers ?? []) {
    void computerState(id).then(
      ({ state, age }) =>
        useComputersStore.setState((now) => ({ states: { ...now.states, [id]: state }, ages: { ...now.ages, [id]: age } })),
      () => undefined,
    );
  }
}

export async function dropComputer(id: string): Promise<void> {
  await removeComputer(id);
  forgetKept(id);
  if (farComputer?.id === id) workOn(null);
  else await refreshComputers();
}
