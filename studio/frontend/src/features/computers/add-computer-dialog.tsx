// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ComputerIcon, LaptopIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FormEvent, type ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { closeCode, codeState, newComputerCode } from "@/features/linked-devices/api";
import type { LinkCode } from "@/features/linked-devices/api";
import { useCopyFeedback } from "@/hooks/use-copy-feedback";
import { type TranslationKey, useT } from "@/i18n";
import { workOn } from "@/lib/far-computer";
import { Tick02Icon } from "@/lib/tick-icon";
import { cn } from "@/lib/utils";
import {
  type Near, allowNear, askNear, closeNear, linkByAddress, linkComputer, lookNear, sayNearSame,
} from "./api";
import { OverSsh } from "./over-ssh";
import { refreshComputers, useComputersStore } from "./store";

const LOOK_MS = 1_000;
const BOX = "rounded-[10px] border";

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

/** Three and three, as people read a number out loud. */
const spoken = (number: string) => `${number.slice(0, 3)} ${number.slice(3)}`;

function Number({ value }: { value: string }) {
  return (
    <output className="select-text font-medium text-3xl tabular-nums tracking-[0.12em]" aria-live="polite">
      {spoken(value)}
    </output>
  );
}

export function Problem({ children }: { children: ReactNode }) {
  return (
    <p role="alert" className="text-destructive text-sm">
      {children}
    </p>
  );
}

export function Added({ id, name, onClose }: { id: string; name: string; onClose: () => void }) {
  const t = useT();
  return (
    <div className={cn(BOX, "flex flex-wrap items-center gap-3 p-4")}>
      <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="size-5 text-switched-on" />
      <p className="min-w-0 flex-1 text-sm">{t("computers.add.added", { name })}</p>
      <Button type="button" variant="outline" size="sm" onClick={onClose}>
        {t("computers.add.stay")}
      </Button>
      <Button type="button" size="sm" onClick={() => workOn({ id, name })}>
        {t("computers.add.open")}
      </Button>
    </div>
  );
}

function Nearby({ onAdded }: { onAdded: (id: string, name: string) => void }) {
  const t = useT();
  const problem = useProblem();
  const [near, setNear] = useState<Near | null>(null);
  const [error, setError] = useState("");
  const done = useRef(false);
  const added = useRef(onAdded);
  added.current = onAdded;

  const take = useCallback((next: Near) => {
    setNear(next);
    if (next.host?.state === "done" && next.host.computer && !done.current) {
      done.current = true;
      added.current(next.host.computer, next.host.name);
    }
  }, []);

  useEffect(() => {
    let over = false;
    let timer = 0;
    const look = async () => {
      await lookNear().then((next) => !over && take(next), () => undefined);
      if (!over) timer = window.setTimeout(look, LOOK_MS);
    };
    void look();
    return () => {
      over = true;
      window.clearTimeout(timer);
      void closeNear().catch(() => undefined);
    };
  }, [take]);

  const run = (work: Promise<Near>) => {
    setError("");
    work.then(take, (failed) => setError(problem(failed)));
  };

  const guest = near?.guest;
  if (guest && (guest.state === "shown" || guest.state === "allowed" || guest.state === "done")) {
    return (
      <div className={cn(BOX, "flex flex-col items-start gap-3 p-4")}>
        <p className="font-medium text-sm">{t("computers.near.asks", { name: guest.name })}</p>
        <Number value={guest.number} />
        {guest.state === "shown" ? (
          <>
            <p className="text-muted-foreground text-sm">{t("computers.near.asksText", { name: guest.name })}</p>
            <div className="flex gap-2">
              <Button type="button" onClick={() => run(allowNear(guest.session, true))}>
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
            {t(guest.state === "done" ? "computers.near.letIn" : "computers.near.nowThere", { name: guest.name })}
          </p>
        )}
        {error ? <Problem>{error}</Problem> : null}
      </div>
    );
  }

  const host = near?.host;
  if (host && (host.state === "waiting" || host.state === "allowed" || host.state === "asking")) {
    return (
      <div className={cn(BOX, "flex flex-col items-start gap-3 p-4")}>
        <p className="font-medium text-sm">{t("computers.near.compare", { name: host.name })}</p>
        {host.number ? <Number value={host.number} /> : <Spinner className="size-5" />}
        <p className="text-muted-foreground text-sm">
          {t(
            host.state === "allowed" && !host.same
              ? "computers.near.allowedThere"
              : host.same
                ? "computers.near.waiting"
                : "computers.near.compareText",
            { name: host.name },
          )}
        </p>
        <div className="flex gap-2">
          <Button type="button" disabled={!host.number || host.same} onClick={() => run(sayNearSame(true))}>
            {host.same ? <Spinner className="size-4" /> : null}
            {t("computers.near.same")}
          </Button>
          <Button type="button" variant="outline" onClick={() => run(sayNearSame(false))}>
            {t("computers.cancel")}
          </Button>
        </div>
        {error ? <Problem>{error}</Problem> : null}
      </div>
    );
  }

  const found = near?.found ?? [];
  const shut = near?.problem ? problem(near.problem) : "";
  const failed = host && host.state !== "done" ? problem(host.state) : "";
  return (
    <div className="flex flex-col gap-3">
      <p className="text-muted-foreground text-sm">{t("computers.near.text")}</p>
      <div className={BOX}>
        {found.length > 0 ? (
          <ul className="flex flex-col">
            {found.map((one) => (
              <li key={one.id} className="flex items-center gap-3 border-t px-4 py-3 first:border-t-0">
                <HugeiconsIcon
                  icon={one.platform === "mac" ? LaptopIcon : ComputerIcon}
                  strokeWidth={1.75}
                  className="size-5 text-muted-foreground"
                />
                <span className="min-w-0 flex-1 truncate font-medium text-sm">{one.name}</span>
                <Button type="button" size="sm" onClick={() => run(askNear(one.id))}>
                  {t("computers.near.connect")}
                </Button>
              </li>
            ))}
          </ul>
        ) : (
          <p className="flex items-center gap-3 px-4 py-5 text-muted-foreground text-sm">
            <Spinner className="size-4" />
            {t("computers.near.looking")}
          </p>
        )}
      </div>
      {near?.name ? (
        <p className="text-muted-foreground text-xs">{t("computers.near.seenAs", { name: near.name })}</p>
      ) : null}
      {error || failed || shut ? <Problem>{error || failed || shut}</Problem> : null}
    </div>
  );
}

function ByCode({ onAdded }: { onAdded: (id: string, name: string) => void }) {
  const t = useT();
  const problem = useProblem();
  const { copied, copy } = useCopyFeedback(1800);
  const [text, setText] = useState("");
  const [address, setAddress] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [mine, setMine] = useState<LinkCode | null>(null);
  const [came, setCame] = useState("");
  const showing = useRef(false);
  const isLink = text.trim().startsWith("bleep:");
  const needsAddress = text.trim() !== "" && !isLink;

  const add = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError("");
    try {
      const computer = await (isLink ? linkComputer(text.trim()) : linkByAddress(address.trim(), text.trim()));
      onAdded(computer.id, computer.name);
    } catch (failed) {
      setError(problem(failed));
    } finally {
      setBusy(false);
    }
  };

  const show = async () => {
    setError("");
    setCame("");
    try {
      setMine(await newComputerCode());
      showing.current = true;
    } catch (failed) {
      setError(failed instanceof Error ? failed.message : problem(failed));
    }
  };

  useEffect(
    () => () => {
      if (showing.current) void closeCode().catch(() => undefined);
    },
    [],
  );
  useEffect(() => {
    if (!mine) return;
    let over = false;
    const look = async () => {
      const state = await codeState(mine.linkedBefore).catch(() => null);
      if (over) return;
      if (state?.linked[0]) {
        showing.current = false;
        setMine(null);
        setCame(state.linked[0].name);
      } else if (state && !state.open) {
        showing.current = false;
        setMine(null);
      } else timer = window.setTimeout(look, LOOK_MS);
    };
    let timer = window.setTimeout(look, LOOK_MS);
    return () => {
      over = true;
      window.clearTimeout(timer);
    };
  }, [mine]);

  return (
    <div className="flex flex-col gap-3">
      <p className="text-muted-foreground text-sm">{t("computers.code.text")}</p>
      <form onSubmit={(event) => void add(event)} className={cn(BOX, "flex flex-col gap-2 p-4")}>
        <label htmlFor="computer-code" className="font-medium text-sm">
          {t("computers.code.theirs")}
        </label>
        <div className="flex gap-2">
          <Input
            id="computer-code"
            value={text}
            autoComplete="off"
            spellCheck={false}
            placeholder={t("computers.code.placeholder")}
            onChange={(event) => setText(event.target.value)}
          />
          <Button type="submit" disabled={busy || !text.trim() || (needsAddress && !address.trim())}>
            {busy ? <Spinner className="size-4" /> : null}
            {t("computers.code.add")}
          </Button>
        </div>
        {needsAddress ? (
          <Input
            value={address}
            autoComplete="off"
            spellCheck={false}
            aria-label={t("computers.code.address")}
            placeholder={t("computers.code.address")}
            onChange={(event) => setAddress(event.target.value)}
          />
        ) : null}
        {error ? <Problem>{error}</Problem> : null}
      </form>
      <div className={cn(BOX, "flex flex-col items-start gap-2 p-4")}>
        <p className="font-medium text-sm">{t("computers.code.mine")}</p>
        {mine ? (
          <>
            <code className="w-full select-text break-all rounded-md bg-muted px-3 py-2 font-mono text-xs">{mine.link}</code>
            <div className="flex flex-wrap items-center gap-3">
              <Button type="button" variant="outline" size="sm" onClick={() => void copy(mine.link)}>
                {t(copied ? "computers.code.copied" : "computers.code.copy")}
              </Button>
              <span className="text-muted-foreground text-xs">{t("computers.code.once")}</span>
            </div>
          </>
        ) : (
          <>
            <p className="text-muted-foreground text-sm">{t("computers.code.mineText")}</p>
            <div className="flex flex-wrap items-center gap-3">
              <Button type="button" variant="outline" size="sm" onClick={() => void show()}>
                {t("computers.code.show")}
              </Button>
              {came ? (
                <span className="flex items-center gap-1.5 text-sm text-switched-on">
                  <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="size-4" />
                  {t("computers.near.letIn", { name: came })}
                </span>
              ) : null}
            </div>
          </>
        )}
      </div>
    </div>
  );
}

type Way = "near" | "code" | "ssh";
const WAYS: { id: Way; name: TranslationKey }[] = [
  { id: "near", name: "computers.add.near" },
  { id: "code", name: "computers.add.code" },
  { id: "ssh", name: "computers.add.ssh" },
];

function Ways({ way, onChange }: { way: Way; onChange: (way: Way) => void }) {
  const t = useT();
  return (
    <div role="radiogroup" aria-label={t("computers.add.title")} className="flex gap-0.5 rounded-[10px] bg-wash-6 p-0.5">
      {WAYS.map((one) => (
        // biome-ignore lint/a11y/useSemanticElements: a boxed choice, like the chat and code switch
        <button
          key={one.id}
          type="button"
          role="radio"
          aria-checked={one.id === way}
          onClick={() => onChange(one.id)}
          className={cn(
            "flex-1 rounded-[8px] px-3 py-1.5 font-medium text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
            one.id === way
              ? "bg-background text-foreground shadow-[0_1px_2px_rgb(0_0_0/0.12)] dark:bg-wash-15 dark:shadow-none"
              : "text-muted-foreground hover:text-foreground",
          )}
        >
          {t(one.name)}
        </button>
      ))}
    </div>
  );
}

export function AddComputerDialog() {
  const t = useT();
  const adding = useComputersStore((state) => state.adding);
  const setAdding = useComputersStore((state) => state.setAdding);
  const [way, setWay] = useState<Way>("near");
  const [added, setAdded] = useState<{ id: string; name: string } | null>(null);
  const onAdded = useCallback((id: string, name: string) => {
    setAdded({ id, name });
    void refreshComputers().catch(() => undefined);
  }, []);
  const close = () => {
    setAdding(false);
    setAdded(null);
    setWay("near");
  };
  return (
    <Dialog open={adding} onOpenChange={(open) => !open && close()}>
      <DialogContent className="grid-cols-[minmax(0,1fr)] gap-4 rounded-[14px] sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>{t("computers.add.title")}</DialogTitle>
          <DialogDescription>{t("computers.add.text")}</DialogDescription>
        </DialogHeader>
        {added ? (
          <Added id={added.id} name={added.name} onClose={close} />
        ) : (
          <>
            <Ways way={way} onChange={setWay} />
            {way === "near" ? (
              <Nearby onAdded={onAdded} />
            ) : way === "code" ? (
              <ByCode onAdded={onAdded} />
            ) : (
              <OverSsh onAdded={onAdded} />
            )}
          </>
        )}
      </DialogContent>
    </Dialog>
  );
}
