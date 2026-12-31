// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactNode, useCallback, useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import type { Level } from "@/features/linked-devices/api";
import { LevelChoice } from "@/features/linked-devices/level-choice";
import { type TranslationKey, useT } from "@/i18n";
import { Tick02Icon } from "@/lib/tick-icon";
import { cn } from "@/lib/utils";
import { type Near, type NearGuest, allowNear, closeNear, lookNear } from "./api";

const LOOK_MS = 1_000;
/** How long it still says that somebody was let in. */
const GLAD_MS = 5_000;
export const BOX = "rounded-[10px] border";

const PROBLEMS: Record<string, TranslationKey> = {
  bad_link: "computers.problem.badLink",
  wrong_code: "computers.problem.wrongCode",
  phone_code: "computers.problem.phoneCode",
  unreachable: "computers.problem.unreachable",
  no_network: "computers.problem.noNetwork",
  busy: "computers.problem.busy",
  refused: "computers.problem.refused",
  gone: "computers.problem.gone",
  wrong: "computers.problem.wrong",
  bad: "computers.problem.gone",
};

export function useProblem(): (problem: unknown) => string {
  const t = useT();
  return (problem) => {
    const code = problem instanceof Error ? problem.message : String(problem);
    return t(PROBLEMS[code] ?? "computers.problem.failed");
  };
}

export function Problem({ children }: { children: ReactNode }) {
  return (
    <p role="alert" className="text-destructive text-sm">
      {children}
    </p>
  );
}

/** Three and three, as people read a number out loud. */
export function NearNumber({ value }: { value: string }) {
  return (
    <output className="select-text font-medium text-3xl tabular-nums tracking-[0.12em]" aria-live="polite">
      {`${value.slice(0, 3)} ${value.slice(3)}`}
    </output>
  );
}

/** While *open*, this computer calls out in its network and can be found and asked there. */
export function useNear(open: boolean) {
  const problem = useProblem();
  const [near, setNear] = useState<Near | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    if (!open) return;
    let over = false;
    let timer = 0;
    const look = async () => {
      // Nobody can compare a number on a page that isn't in sight.
      if (!document.hidden) await lookNear().then((next) => !over && setNear(next), () => undefined);
      if (!over) timer = window.setTimeout(look, LOOK_MS);
    };
    void look();
    return () => {
      over = true;
      window.clearTimeout(timer);
      setNear(null);
      void closeNear().catch(() => undefined);
    };
  }, [open]);
  const run = useCallback(
    (work: Promise<Near>) => {
      setError("");
      work.then(setNear, (failed) => setError(problem(failed)));
    },
    [problem],
  );
  // Who asks to be let in and has shown a number.
  const asking = near?.guest ?? null;
  const letIn = asking?.state === "done" ? asking.session : "";
  const [past, setPast] = useState("");
  useEffect(() => {
    if (!letIn) return;
    const timer = window.setTimeout(() => setPast(letIn), GLAD_MS);
    return () => window.clearTimeout(timer);
  }, [letIn]);
  const guest = asking && asking.state !== "refused" && asking.session !== past ? asking : null;
  return { near, guest, error, run };
}

/** Somebody asks to use this computer. A phone gets what is chosen here; a computer gets everything. */
export function GuestAsks({ guest, error, run }: { guest: NearGuest; error: string; run: (work: Promise<Near>) => void }) {
  const t = useT();
  const [level, setLevel] = useState<Level>("full");
  const phone = guest.kind === "phone";
  const { name } = guest;
  if (guest.state === "done") {
    return (
      <p role="status" className={cn(BOX, "flex min-h-14 items-center gap-2 px-4 py-3 text-sm text-switched-on")}>
        <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="size-4 shrink-0" />
        {t("computers.near.letIn", { name })}
      </p>
    );
  }
  return (
    <div className={cn(BOX, "flex flex-col items-start gap-3 p-4")}>
      <p className="font-medium text-sm">{t("computers.near.asks", { name })}</p>
      <NearNumber value={guest.number} />
      {guest.state === "shown" ? (
        <>
          <p className="text-muted-foreground text-sm">
            {t(phone ? "computers.near.asksPhoneText" : "computers.near.asksText", { name })}
          </p>
          {phone ? <LevelChoice level={level} onChange={setLevel} /> : null}
          <div className="flex gap-2">
            <Button type="button" variant="dark" onClick={() => run(allowNear(guest.session, true, phone ? level : undefined))}>
              {t("computers.near.allow")}
            </Button>
            <Button type="button" variant="outline" onClick={() => run(allowNear(guest.session, false))}>
              {t("computers.near.refuse")}
            </Button>
          </div>
        </>
      ) : (
        <p className="flex items-center gap-2 text-sm text-switched-on">
          <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="size-4" />
          {t("computers.near.nowThere", { name })}
        </p>
      )}
      {error ? <Problem>{error}</Problem> : null}
    </div>
  );
}
