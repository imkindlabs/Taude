// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { Suspense, lazy } from "react";
import { useComputersStore } from "./store";

const Dialog = lazy(() =>
  import("./add-computer-dialog").then((module) => ({ default: module.AddComputerDialog })),
);

const Update = lazy(() =>
  import("./update-computer-dialog").then((module) => ({ default: module.UpdateComputerDialog })),
);

/** The windows that add a computer or update the Bleep on one, fetched when they are asked for the first time. */
export function AddComputer() {
  const adding = useComputersStore((state) => state.adding);
  const updating = useComputersStore((state) => state.updating);
  return adding || updating ? (
    <Suspense fallback={null}>
      {adding ? <Dialog /> : updating ? <Update key={updating.id} computer={updating} /> : null}
    </Suspense>
  ) : null;
}
