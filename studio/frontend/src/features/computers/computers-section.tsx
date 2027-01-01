// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ComputerIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useEffect, useState } from "react";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { DropdownMenu, DropdownMenuContent, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { SettingsSection } from "@/features/settings/components/settings-section";
import { useT } from "@/i18n";
import { farComputer, workOn } from "@/lib/far-computer";
import { toast } from "@/lib/toast";
import { type Computer, renameComputer } from "./api";
import { ClipboardItems } from "./clipboard-items";
import { dropComputer, lookAtComputers, refreshComputers, useComputersStore } from "./store";

function Row({ computer, onRemove }: { computer: Computer; onRemove: () => void }) {
  const t = useT();
  const state = useComputersStore((store) => store.states[computer.id]);
  const age = useComputersStore((store) => store.ages[computer.id]);
  const setUpdating = useComputersStore((store) => store.setUpdating);
  const [name, setName] = useState(computer.name);
  useEffect(() => setName(computer.name), [computer.name]);
  const save = () => {
    const next = name.trim();
    if (!next || next === computer.name) setName(computer.name);
    else
      void renameComputer(computer.id, next)
        .then(refreshComputers)
        .catch(() => toast.error(t("computers.problem.failed")));
  };
  return (
    <li className="flex flex-wrap items-center gap-3 border-t py-3 first:border-t-0">
      <HugeiconsIcon icon={ComputerIcon} strokeWidth={1.75} className="size-5 text-muted-foreground" />
      <div className="flex min-w-[calc(10rem*var(--ui-space-scale,1))] flex-1 basis-0 flex-col gap-0.5">
        <Input
          value={name}
          maxLength={60}
          aria-label={t("computers.list.name", { name: computer.name })}
          onChange={(event) => setName(event.target.value)}
          onBlur={save}
          onKeyDown={(event) => {
            if (event.key === "Enter") event.currentTarget.blur();
          }}
          className="h-8 border-transparent bg-transparent px-2 font-medium text-sm hover:border-border dark:bg-transparent"
        />
        <span className="px-2 text-muted-foreground text-xs">
          {t(
            state === undefined
              ? "computers.looking"
              : state === "sign_in"
                ? "computers.signIn"
              : state === "here" || state === "asleep"
                ? computer.ssh
                  ? "computers.overSsh"
                  : "computers.ready"
                : state === "unreachable"
                  ? "computers.unreachable"
                  : "computers.notLinked",
          )}
          {age === "older" || age === "newer" ? (
            <>
              {" · "}
              <bdi>{t(age === "older" ? "computers.age.older" : "computers.age.newer")}</bdi>
            </>
          ) : null}
        </span>
      </div>
      {age === "older" && computer.ssh ? (
        <Button type="button" size="sm" variant="outline" onClick={() => setUpdating(computer)}>
          {t("computers.age.update")}
        </Button>
      ) : null}
      <DropdownMenu>
        <DropdownMenuTrigger asChild={true}>
          <Button type="button" size="sm" variant="outline">
            {t("computers.clipboard.menu")}
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="pill-menu-items">
          <ClipboardItems computer={computer} />
        </DropdownMenuContent>
      </DropdownMenu>
      {farComputer?.id === computer.id ? null : (
        <Button type="button" size="sm" variant="outline" onClick={() => workOn(computer)}>
          {t("computers.list.open")}
        </Button>
      )}
      <Button type="button" variant="outline" size="sm" onClick={onRemove}>
        {t("computers.list.remove")}
      </Button>
    </li>
  );
}

/** The computers this one can use, in Settings. */
export function ComputersSection() {
  const t = useT();
  const { computers, setAdding } = useComputersStore();
  const [removing, setRemoving] = useState<Computer | null>(null);
  useEffect(() => void lookAtComputers(), []);
  return (
    <SettingsSection title={t("computers.list.title")} description={t("computers.list.text")}>
      {computers?.length ? (
        <ul className="flex flex-col">
          {computers.map((computer) => (
            <Row key={computer.id} computer={computer} onRemove={() => setRemoving(computer)} />
          ))}
        </ul>
      ) : (
        <p className="py-3 text-muted-foreground text-sm">{t("computers.list.empty")}</p>
      )}
      <div className="py-3">
        <Button type="button" onClick={() => setAdding(true)}>
          {t("computers.add.title")}
        </Button>
      </div>
      <AlertDialog open={removing !== null} onOpenChange={(open) => !open && setRemoving(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("computers.list.removeTitle", { name: removing?.name ?? "" })}</AlertDialogTitle>
            <AlertDialogDescription>{t("computers.list.removeText")}</AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>{t("computers.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              onClick={() => {
                const gone = removing;
                setRemoving(null);
                if (gone) void dropComputer(gone.id).catch(() => toast.error(t("computers.problem.failed")));
              }}
            >
              {t("computers.list.remove")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </SettingsSection>
  );
}
