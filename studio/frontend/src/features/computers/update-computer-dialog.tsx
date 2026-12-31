// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useT } from "@/i18n";
import { farComputer } from "@/lib/far-computer";
import { toast } from "@/lib/toast";
import type { Computer } from "./api";
import { OverSsh } from "./over-ssh";
import { lookAtComputers, useComputersStore } from "./store";

/** Puts this computer's Taude on one that is reached over SSH and has an older one. */
export function UpdateComputerDialog({ computer }: { computer: Computer }) {
  const t = useT();
  const setUpdating = useComputersStore((state) => state.setUpdating);
  const [going, setGoing] = useState(false);
  const close = () => setUpdating(null);
  const done = () => {
    close();
    // The window was made for the old one's answers.
    if (farComputer?.id === computer.id) window.location.reload();
    else {
      toast.success(t("computers.age.updated", { name: computer.name }));
      void lookAtComputers();
    }
  };
  return (
    <Dialog open={true} onOpenChange={(open) => !open && close()}>
      <DialogContent className="grid-cols-[minmax(0,1fr)] gap-4 rounded-[14px] sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>{t("computers.age.title", { name: computer.name })}</DialogTitle>
          <DialogDescription>{t("computers.age.text")}</DialogDescription>
        </DialogHeader>
        {going ? (
          <OverSsh computer={computer.id} update={true} onAdded={done} />
        ) : (
          <div className="flex gap-2">
            <Button type="button" variant="dark" autoFocus={true} onClick={() => setGoing(true)}>
              {t("computers.age.update")}
            </Button>
            <Button type="button" variant="outline" onClick={close}>
              {t("computers.cancel")}
            </Button>
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}
