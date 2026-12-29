// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { ComputerIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import { useT } from "@/i18n";
import { farComputer, workOn } from "@/lib/far-computer";
import { onFarTrouble } from "@/lib/far-trouble";
import { type ComputerState, computerState } from "./api";
import { OverSsh } from "./over-ssh";

const AGAIN_MS = 5_000;

/** Covers the window while the computer it works on does not answer. */
export function AwayPage() {
  const t = useT();
  const [state, setState] = useState<ComputerState>("here");
  const [looking, setLooking] = useState(false);
  const reached = useRef(false);
  const busy = useRef(false);

  const look = useRef(async () => {
    if (!farComputer || busy.current) return;
    busy.current = true;
    try {
      const told = await computerState(farComputer.id, true);
      setState((before) => {
        if (told.state === "here" && before !== "here") {
          // What failed meanwhile is asked for again; a window that never got going starts afresh.
          if (reached.current) window.dispatchEvent(new Event("online"));
          else window.location.reload();
        }
        return told.state;
      });
      if (told.state === "here") {
        reached.current = true;
        const computer = farComputer;
        void import("./age").then((module) => module.tellAge(computer, told.age));
      }
    } catch {
      // This computer's own server has a page of its own for that.
    } finally {
      busy.current = false;
    }
  });

  useEffect(() => {
    if (!farComputer) return;
    const run = look.current;
    void run();
    return onFarTrouble(() => void run());
  }, []);
  const away = state !== "here";
  useEffect(() => {
    if (!away) return;
    const timer = window.setInterval(() => void look.current(), AGAIN_MS);
    return () => window.clearInterval(timer);
  }, [away]);

  if (!farComputer || !away) return null;
  // The quiet looks every few seconds are not worth a moving sign.
  const again = () => {
    setLooking(true);
    void look.current().finally(() => window.setTimeout(() => setLooking(false), 600));
  };
  const name = farComputer.name;
  const signIn = state === "sign_in";
  const removed = !signIn && state !== "unreachable";
  return (
    <div
      role="alertdialog"
      aria-labelledby="far-away-title"
      className="fixed inset-0 top-[var(--studio-window-chrome-top,0px)] z-[60] flex flex-col items-center justify-center gap-4 bg-background p-6 text-center"
    >
      <HugeiconsIcon icon={ComputerIcon} strokeWidth={1.5} className="size-10 text-muted-foreground" />
      <h1 id="far-away-title" className="font-heading font-semibold text-xl">
        {t(signIn ? "computers.away.signInTitle" : removed ? "computers.away.removed" : "computers.away.title", { name })}
      </h1>
      <p className="max-w-md text-muted-foreground text-sm">
        {t(signIn ? "computers.away.signInText" : removed ? "computers.away.removedText" : "computers.away.text")}
      </p>
      {signIn ? (
        <div className="w-full max-w-md">
          <OverSsh computer={farComputer.id} onAdded={(id, known) => workOn({ id, name: known })} />
        </div>
      ) : null}
      <div className="mt-2 flex flex-wrap justify-center gap-2">
        <Button type="button" variant={signIn ? "outline" : "default"} autoFocus={!signIn} onClick={() => workOn(null)}>
          {t("computers.away.back")}
        </Button>
        {removed || signIn ? null : (
          <Button type="button" variant="outline" disabled={looking} onClick={again}>
            {looking ? <Spinner className="size-4" /> : null}
            {t("computers.away.again")}
          </Button>
        )}
      </div>
    </div>
  );
}
