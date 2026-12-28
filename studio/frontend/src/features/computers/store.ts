// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { farComputer, forgetKept, workOn } from "@/lib/far-computer";
import { type Computer, type ComputerState, computerState, listComputers, removeComputer } from "./api";

interface ComputersStore {
  /** null until it was asked for once. */
  computers: Computer[] | null;
  /** What this computer is called. */
  name: string;
  states: Record<string, ComputerState | undefined>;
  adding: boolean;
  setAdding: (adding: boolean) => void;
  refresh: () => Promise<Computer[]>;
}

export const useComputersStore = create<ComputersStore>((set) => ({
  computers: null,
  name: "",
  states: {},
  adding: false,
  setAdding: (adding) => set({ adding }),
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
      ({ state }) => useComputersStore.setState((now) => ({ states: { ...now.states, [id]: state } })),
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
