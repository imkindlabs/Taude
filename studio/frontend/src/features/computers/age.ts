// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { translate } from "@/i18n";
import { toast } from "@/lib/toast";
import type { Age } from "./api";
import { useComputersStore } from "./store";

const TOLD_KEY = "taude.told-age";
const LONG_MS = 12_000;

/** Says once that the Taude over there is another one than this, and offers to update it where that can be done from here. */
export async function tellAge({ id, name }: { id: string; name: string }, age: Age | null | undefined): Promise<void> {
  if (!age) return;
  const told = localStorage.getItem(TOLD_KEY);
  if (age === "same") {
    if (told) localStorage.removeItem(TOLD_KEY);
    return;
  }
  if (told === age) return;
  localStorage.setItem(TOLD_KEY, age);
  const all = await useComputersStore.getState().refresh().catch(() => []);
  const computer = all.find((one) => one.id === id);
  if (age === "newer") toast(translate("computers.age.newerThere", { name }), { duration: LONG_MS });
  else if (computer?.ssh) {
    toast(translate("computers.age.olderOverSsh", { name }), {
      duration: LONG_MS,
      action: {
        label: translate("computers.age.update"),
        onClick: () => useComputersStore.getState().setUpdating(computer),
      },
    });
  } else toast(translate("computers.age.olderThere", { name }), { duration: LONG_MS });
}
