// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ComputerTerminal01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FormEvent, type ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { DisclosureSummary } from "@/components/context-summary";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { type TranslationKey, useT } from "@/i18n";
import { Tick02Icon } from "@/lib/tick-icon";
import { cn } from "@/lib/utils";
import {
  type SshAnswer, type SshPlaces, type SshQuestion, type SshSession, answerSsh, lookSsh, startSsh, stopSsh,
} from "./api";
import { useComputersStore } from "./store";

const LOOK_MS = 700;
const BOX = "rounded-[10px] border";

const STEPS: Record<string, TranslationKey> = {
  python: "computers.ssh.step.python",
  bleep: "computers.ssh.step.bleep",
  parts: "computers.ssh.step.parts",
  engine: "computers.ssh.step.engine",
  start: "computers.ssh.step.start",
};
const FAILURES: Record<string, TranslationKey> = {
  bad_address: "computers.ssh.failed.badAddress",
  bad_settings: "computers.ssh.failed.badSettings",
  no_such_host: "computers.ssh.failed.noSuchHost",
  unreachable: "computers.ssh.failed.unreachable",
  denied: "computers.ssh.failed.denied",
  changed: "computers.ssh.failed.changed",
  cut: "computers.ssh.failed.cut",
  slow: "computers.ssh.failed.slow",
  no_shell: "computers.ssh.failed.noShell",
  not_started: "computers.ssh.failed.notStarted",
  windows_by_hand: "computers.ssh.failed.windowsByHand",
  other_system: "computers.ssh.failed.otherSystem",
  old_system: "computers.ssh.failed.oldSystem",
  no_room: "computers.ssh.failed.noRoom",
  no_internet: "computers.ssh.failed.noInternet",
  no_internet_there: "computers.ssh.failed.noInternetThere",
  restart_there: "computers.ssh.failed.restartThere",
  // Somebody updated it in the meantime.
  same: "computers.age.alreadyNew",
};

type Say = (answer: Omit<SshAnswer, "question">) => void;

function Ask({ title, text, children }: { title: string; text?: ReactNode; children: ReactNode }) {
  return (
    <div className={cn(BOX, "flex flex-col gap-3 p-4 text-left")}>
      <p className="font-medium text-sm">{title}</p>
      {text ? <p className="text-muted-foreground text-sm">{text}</p> : null}
      {children}
    </div>
  );
}

function Typed({ question, say, onStop }: { question: SshQuestion; say: Say; onStop: () => void }) {
  const t = useT();
  const [value, setValue] = useState(question.value ?? "");
  const [keep, setKeep] = useState(true);
  const { kind, where = "", wrong } = question;
  const secret = kind !== "user";
  const title =
    kind === "user"
      ? t("computers.ssh.user", { where })
      : kind === "password"
        ? t("computers.ssh.password", { where })
        : t("computers.ssh.phrase", { file: question.file ?? "" });
  const send = (event: FormEvent) => {
    event.preventDefault();
    if (value) say({ value, key: kind === "password" && question.key === true && keep });
  };
  return (
    <form onSubmit={send}>
      <Ask title={title} text={kind === "phrase" ? t("computers.ssh.phraseText") : undefined}>
        <Input
          autoFocus={true}
          type={secret ? "password" : "text"}
          value={value}
          autoComplete="off"
          spellCheck={false}
          aria-label={title}
          aria-invalid={wrong || undefined}
          onChange={(event) => setValue(event.target.value)}
        />
        {wrong ? (
          <p role="alert" className="text-destructive text-sm">
            {t("computers.ssh.wrong")}
          </p>
        ) : null}
        {kind === "password" && question.key ? (
          // biome-ignore lint/a11y/noLabelWithoutControl: the box is the control inside it
          <label className="flex cursor-pointer items-start gap-2.5 text-sm">
            <Checkbox checked={keep} onCheckedChange={(on) => setKeep(on === true)} className="mt-0.5" />
            <span className="flex flex-col gap-0.5">
              {t("computers.ssh.keep")}
              <span className="text-muted-foreground text-xs">{t("computers.ssh.keepText")}</span>
            </span>
          </label>
        ) : null}
        <div className="flex gap-2">
          <Button type="submit" variant="dark" disabled={!value}>
            {t("computers.ssh.next")}
          </Button>
          <Button type="button" variant="outline" onClick={kind === "phrase" ? () => say({}) : onStop}>
            {t(kind === "phrase" ? "computers.ssh.skip" : "computers.cancel")}
          </Button>
        </div>
      </Ask>
    </form>
  );
}

function Codes({ question, say, onStop }: { question: SshQuestion; say: Say; onStop: () => void }) {
  const t = useT();
  const prompts = question.prompts ?? [];
  const [values, setValues] = useState(() => prompts.map(() => ""));
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        say({ values });
      }}
    >
      <Ask title={t("computers.ssh.code", { where: question.where ?? "" })} text={question.text || undefined}>
        {prompts.map((prompt, index) => (
          // biome-ignore lint/suspicious/noArrayIndexKey: the prompts of one question never move
          <label key={index} className="flex flex-col gap-1.5 text-sm">
            {prompt.text}
            <Input
              autoFocus={index === 0}
              type={prompt.hidden ? "password" : "text"}
              autoComplete="off"
              spellCheck={false}
              value={values[index]}
              onChange={(event) => {
                const typed = event.target.value;
                setValues((before) => before.map((one, at) => (at === index ? typed : one)));
              }}
            />
          </label>
        ))}
        <div className="flex gap-2">
          <Button type="submit" variant="dark">{t("computers.ssh.next")}</Button>
          <Button type="button" variant="outline" onClick={onStop}>
            {t("computers.cancel")}
          </Button>
        </div>
      </Ask>
    </form>
  );
}

function Question({ question, say, onStop }: { question: SshQuestion; say: Say; onStop: () => void }) {
  const t = useT();
  if (question.kind === "host") {
    return (
      <Ask
        title={t("computers.ssh.host", { where: question.where ?? "" })}
        text={t("computers.ssh.hostText", { where: question.where ?? "" })}
      >
        <code className="select-text break-all rounded-md bg-muted px-3 py-2 font-mono text-xs">
          {question.type?.toUpperCase()} {question.fingerprint}
        </code>
        <div className="flex gap-2">
          <Button type="button" variant="dark" autoFocus={true} onClick={() => say({ yes: true })}>
            {t("computers.ssh.hostYes")}
          </Button>
          <Button type="button" variant="outline" onClick={onStop}>
            {t("computers.cancel")}
          </Button>
        </div>
      </Ask>
    );
  }
  if (question.kind === "setup") {
    const found = [question.system, question.gpu, question.freeGb ? t("computers.ssh.free", { gb: question.freeGb }) : ""];
    return (
      <Ask title={t("computers.ssh.setup")} text={t("computers.ssh.setupText")}>
        <p className="select-text text-muted-foreground text-xs">{found.filter(Boolean).join(" · ")}</p>
        <div className="flex gap-2">
          <Button type="button" variant="dark" autoFocus={true} onClick={() => say({ yes: true })}>
            {t("computers.ssh.setupYes")}
          </Button>
          <Button type="button" variant="outline" onClick={onStop}>
            {t("computers.cancel")}
          </Button>
        </div>
      </Ask>
    );
  }
  if (question.kind === "code") return <Codes question={question} say={say} onStop={onStop} />;
  return <Typed question={question} say={say} onStop={onStop} />;
}

function Progress({ session, update, onStop }: { session: SshSession; update?: boolean; onStop: () => void }) {
  const t = useT();
  if (session.state !== "setup") {
    return (
      <div className={cn(BOX, "flex items-center gap-3 px-4 py-5 text-left text-sm")}>
        <Spinner className="size-4" />
        <span className="min-w-0 flex-1 truncate">
          {t(session.state === "opening" ? "computers.ssh.opening" : "computers.ssh.connecting", { where: session.host })}
        </span>
        <Button type="button" variant="outline" size="sm" onClick={onStop}>
          {t("computers.cancel")}
        </Button>
      </div>
    );
  }
  return (
    <div className={cn(BOX, "flex flex-col gap-3 p-4 text-left")}>
      <p className="font-medium text-sm">{t(update ? "computers.age.going" : "computers.ssh.settingUp", { where: session.host })}</p>
      <ol className="flex flex-col gap-2.5">
        {session.steps.map((step) => (
          <li key={step.id} className="flex items-start gap-3 text-sm" aria-current={step.state === "now" ? "step" : undefined}>
            <span className="flex size-5 shrink-0 items-center justify-center">
              {step.state === "done" ? (
                <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="size-4 text-switched-on" />
              ) : step.state === "now" ? (
                <Spinner className="size-4" />
              ) : (
                <span className="size-1.5 rounded-full bg-muted-foreground/40" />
              )}
            </span>
            <span className="flex min-w-0 flex-1 flex-col">
              <span className={cn(step.state === "next" && "text-muted-foreground")}>
                {STEPS[step.id] ? t(STEPS[step.id]) : step.id}
              </span>
              {step.state === "now" && step.detail ? (
                <span className="truncate font-mono text-muted-foreground text-xs">{step.detail}</span>
              ) : null}
            </span>
          </li>
        ))}
      </ol>
      <div className="flex items-center gap-3">
        <Button type="button" variant="outline" size="sm" onClick={onStop}>
          {t("computers.cancel")}
        </Button>
        <p className="text-muted-foreground text-xs">{t("computers.ssh.goesOn")}</p>
      </div>
    </div>
  );
}

function Failure({ session, onAgain }: { session: SshSession; onAgain: () => void }) {
  const t = useT();
  const { code, text } = session.problem ?? { code: "failed", text: "" };
  return (
    <div className={cn(BOX, "flex flex-col items-start gap-3 p-4 text-left")}>
      <p role="alert" className="text-sm">
        {t(FAILURES[code] ?? "computers.problem.failed", { where: session.host })}
      </p>
      {text ? (
        <details className="w-full text-muted-foreground text-xs">
          <DisclosureSummary>{t("computers.ssh.details")}</DisclosureSummary>
          <pre className="mt-2 max-h-40 select-text overflow-auto whitespace-pre-wrap break-words rounded-md bg-muted px-3 py-2 font-mono">
            {text}
          </pre>
        </details>
      ) : null}
      <Button type="button" variant="outline" size="sm" onClick={onAgain}>
        {t("computers.away.again")}
      </Button>
    </div>
  );
}

/**
 * A server, or anything else one signs in to with SSH. With *computer*, sign in to that one again; with
 * *update* as well, this computer's Bleep goes there.
 */
export function OverSsh({ computer, update, onAdded }: {
  computer?: string;
  update?: boolean;
  onAdded: (id: string, name: string) => void;
}) {
  const t = useT();
  const [places, setPlaces] = useState<SshPlaces | null>(null);
  const [address, setAddress] = useState("");
  const [error, setError] = useState("");
  const done = useRef(false);
  const added = useRef(onAdded);
  added.current = onAdded;
  const session = places?.session ?? null;
  const latest = useRef<SshSession | null>(null);
  latest.current = session;

  const take = useCallback((next: SshSession | null) => {
    setPlaces((before) => (before ? { ...before, session: next } : before));
    if (next?.state === "done" && next.computer && !done.current) {
      done.current = true;
      const { computer: id, host } = next;
      // The list knows what it calls itself; until then the typed name will do.
      void stopSsh()
        .catch(() => undefined)
        .then(() => useComputersStore.getState().refresh())
        .then((all) => added.current(id, all.find((one) => one.id === id)?.name ?? host));
    }
  }, []);

  const start = useCallback(
    (what: { address?: string; computer?: string; update?: boolean }) => {
      setError("");
      startSsh(what).then(take, (failed) => setError(failed instanceof Error ? failed.message : "failed"));
    },
    [take],
  );

  useEffect(() => {
    let over = false;
    let timer = 0;
    const look = async () => {
      const next = await lookSsh().catch(() => null);
      if (over) return;
      if (next) {
        setPlaces(next);
        take(next.session);
      }
      timer = window.setTimeout(look, LOOK_MS);
    };
    void (async () => {
      if (computer) await startSsh({ computer, update }).catch((failed) => setError(failed instanceof Error ? failed.message : "failed"));
      if (!over) void look();
    })();
    return () => {
      over = true;
      window.clearTimeout(timer);
      // Setting up goes on by itself. A question nobody answers does not.
      if (latest.current && latest.current.state !== "setup" && !done.current) void stopSsh().catch(() => undefined);
    };
  }, [computer, update, take]);

  const stop = () => {
    void stopSsh().catch(() => undefined);
    take(null);
  };
  const say = (question: number) => (answer: Omit<SshAnswer, "question">) => {
    answerSsh({ question, ...answer }).then(take, () => undefined);
  };

  if (!places) return <Spinner className="mx-auto my-6 size-5" />;
  if (!places.available) return <p className="text-muted-foreground text-sm">{t("computers.ssh.notHere")}</p>;
  if (session && !(session.state === "failed" && session.problem?.code === "cancelled")) {
    if (session.question) {
      return <Question key={session.question.id} question={session.question} say={say(session.question.id)} onStop={stop} />;
    }
    if (session.state === "failed") {
      return <Failure session={session} onAgain={computer ? () => start({ computer, update }) : stop} />;
    }
    return <Progress session={session} update={update} onStop={stop} />;
  }
  if (update && error) {
    return (
      <p role="alert" className="text-sm">
        {t(FAILURES[error] ?? "computers.problem.failed", { where: "" })}
      </p>
    );
  }
  if (computer) {
    return (
      <Button type="button" variant="dark" onClick={() => start({ computer, update })}>
        {t(update ? "computers.age.update" : "computers.away.signIn")}
      </Button>
    );
  }

  return (
    <div className="flex flex-col gap-3">
      <p className="text-muted-foreground text-sm">{t("computers.ssh.text")}</p>
      <form
        className={cn(BOX, "flex flex-col gap-2 p-4")}
        onSubmit={(event) => {
          event.preventDefault();
          start({ address });
        }}
      >
        <label htmlFor="computer-ssh" className="font-medium text-sm">
          {t("computers.ssh.address")}
        </label>
        <div className="flex gap-2">
          <Input
            id="computer-ssh"
            value={address}
            autoComplete="off"
            autoCapitalize="none"
            spellCheck={false}
            placeholder={t("computers.ssh.placeholder")}
            onChange={(event) => setAddress(event.target.value)}
          />
          <Button type="submit" variant="dark" disabled={!address.trim()}>
            {t("computers.near.connect")}
          </Button>
        </div>
        {error ? (
          <p role="alert" className="text-destructive text-sm">
            {t(FAILURES[error] ?? "computers.problem.failed", { where: address })}
          </p>
        ) : null}
      </form>
      {places.hosts.length > 0 ? (
        <div className={BOX}>
          <p className="px-4 pt-3 font-medium text-sm">{t("computers.ssh.known")}</p>
          <ul className="flex max-h-60 flex-col overflow-y-auto">
            {places.hosts.map((one) => (
              <li key={one.host} className="flex items-center gap-3 border-t px-4 py-2.5 first:border-t-0">
                <HugeiconsIcon
                  icon={ComputerTerminal01Icon}
                  strokeWidth={1.75}
                  className="size-5 shrink-0 text-muted-foreground"
                />
                <span className="flex min-w-0 flex-1 flex-col">
                  <span className="truncate font-medium text-sm">{one.host}</span>
                  {one.where === one.host ? null : (
                    <span className="truncate text-muted-foreground text-xs">{one.where}</span>
                  )}
                </span>
                <Button type="button" size="sm" variant="outline" onClick={() => start({ address: one.host })}>
                  {t("computers.near.connect")}
                </Button>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
    </div>
  );
}
