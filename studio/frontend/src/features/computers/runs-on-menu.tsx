// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ComputerIcon, LaptopIcon, PlusSignIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { DropdownMenuItem, DropdownMenuLabel, DropdownMenuSeparator } from "@/components/ui/dropdown-menu";
import { useT } from "@/i18n";
import { farComputer, workOn } from "@/lib/far-computer";
import { Tick02Icon } from "@/lib/tick-icon";
import { cn } from "@/lib/utils";
import { useComputersStore } from "./store";

const ICON = "size-4 shrink-0 text-muted-foreground";

function Row({
  icon, name, text, on, dim, onPick,
}: {
  icon: typeof LaptopIcon;
  name: string;
  text: string;
  on: boolean;
  dim?: boolean;
  onPick: () => void;
}) {
  return (
    <DropdownMenuItem onSelect={on ? undefined : onPick} className="items-start gap-2.5 py-1.5" aria-current={on}>
      <HugeiconsIcon icon={icon} strokeWidth={1.75} className={cn(ICON, "mt-0.5", dim && "opacity-50")} />
      <span className="flex min-w-0 flex-1 flex-col">
        <span className={cn("truncate", dim && "text-muted-foreground")}>{name}</span>
        <span className="truncate text-muted-foreground text-ui-12">{text}</span>
      </span>
      {on ? <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="mt-0.5 size-4 shrink-0 text-switched-on" /> : null}
    </DropdownMenuItem>
  );
}

/** Where the work happens, for any menu. */
export function RunsOnItems() {
  const t = useT();
  const { computers, states, ages, setAdding } = useComputersStore();
  return (
    <>
      <DropdownMenuLabel className="px-3 pb-1 pt-2 font-normal text-muted-foreground">
        {t("computers.runsOn")}
      </DropdownMenuLabel>
      <Row
        icon={LaptopIcon}
        name={t("computers.thisComputer")}
        text={t("computers.thisComputerText")}
        on={farComputer === null}
        onPick={() => workOn(null)}
      />
      {(computers ?? []).map((computer) => {
        const state = states[computer.id];
        const away = state === "unreachable" || state === "not_linked";
        const age = ages[computer.id];
        return (
          <Row
            key={computer.id}
            icon={ComputerIcon}
            name={computer.name}
            text={
              state === undefined
                ? t("computers.looking")
                : state === "not_linked"
                  ? t("computers.notLinked")
                  : state === "sign_in"
                    ? t("computers.signIn")
                    : away
                    ? t("computers.unreachable")
                    : age === "older" || age === "newer"
                      ? t(age === "older" ? "computers.age.older" : "computers.age.newer")
                    : computer.ssh
                      ? t("computers.overSsh")
                      : t("computers.ready")
            }
            on={farComputer?.id === computer.id}
            dim={away}
            onPick={() => workOn(computer)}
          />
        );
      })}
      <DropdownMenuSeparator />
      <DropdownMenuItem onSelect={() => setAdding(true)} className="gap-2.5">
        <HugeiconsIcon icon={PlusSignIcon} strokeWidth={1.75} className={ICON} />
        {t("computers.add.title")}
      </DropdownMenuItem>
    </>
  );
}
