// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { Suspense, lazy } from "react";
import { useComputersStore } from "./store";

const Dialog = lazy(() =>
  import("./add-computer-dialog").then((module) => ({ default: module.AddComputerDialog })),
);

/** The window that adds a computer, fetched when it is asked for the first time. */
export function AddComputer() {
  const adding = useComputersStore((state) => state.adding);
  return adding ? (
    <Suspense fallback={null}>
      <Dialog />
    </Suspense>
  ) : null;
}
