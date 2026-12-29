// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { GithubIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FormEvent, type ReactElement, useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { Switch } from "@/components/ui/switch";
import { type TranslationKey, useT } from "@/i18n";
import { copyToClipboard } from "@/lib/copy-to-clipboard";
import { openExternalLink } from "@/lib/open-link";
import {
  connectWithCli,
  connectWithToken,
  disconnectGitHub,
  pollCode,
  refreshGitHub,
  setModelsMayUse,
  startCode,
  useGitHub,
} from "./github-store";

const SIGNED_IN = {
  cli: "github.dialog.withCli",
  code: "github.dialog.withCode",
  token: "github.dialog.withToken",
} as const satisfies Record<string, TranslationKey>;

function Way({ title, text, children }: { title: string; text: string; children: ReactElement }) {
  return (
    <section className="flex flex-col gap-3 rounded-[10px] border p-4">
      <div>
        <h3 className="font-medium text-sm">{title}</h3>
        <p className="mt-1 text-muted-foreground text-sm">{text}</p>
      </div>
      {children}
    </section>
  );
}

function CodeSignIn({ run }: { run: (work: () => Promise<unknown>) => Promise<void> }) {
  const t = useT();
  const [code, setCode] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    return () => {
      live.current = false;
    };
  }, []);
  const start = () =>
    run(async () => {
      const flow = await startCode();
      setCode(flow.code);
      // Before the browser takes the focus: only the page in front may write to the clipboard.
      setCopied(await copyToClipboard(flow.code));
      openExternalLink(flow.url);
      let wait = flow.wait;
      try {
        while (live.current) {
          await new Promise((done) => setTimeout(done, wait * 1000));
          if (!live.current) return;
          const found = await pollCode(flow.id);
          if (!found.pending) return;
          wait = found.wait;
        }
      } finally {
        if (live.current) setCode(null);
      }
    });
  return code ? (
    <div className="flex flex-col gap-2">
      <div className="flex items-center gap-3">
        <code className="rounded-md bg-muted px-3 py-2 font-mono text-lg tracking-widest">{code}</code>
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={() => void copyToClipboard(code).then((done) => done && setCopied(true))}
        >
          {t("settings.apiKeys.copy")}
        </Button>
        <span className="flex items-center gap-2 text-muted-foreground text-sm">
          <Spinner className="size-3.5" />
          {t("github.dialog.waiting")}
        </span>
      </div>
      {copied ? <p className="text-muted-foreground text-sm">{t("github.dialog.pasteCode")}</p> : null}
    </div>
  ) : (
    <Button type="button" variant="dark" className="self-start" onClick={() => void start()}>
      {t("github.dialog.signIn")}
    </Button>
  );
}

export function GitHubDialog(): ReactElement {
  const t = useT();
  const open = useGitHub((state) => state.dialogOpen);
  const status = useGitHub((state) => state.status);
  const modelsMayUse = useGitHub((state) => state.modelsMayUse);
  const [token, setToken] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (open) void refreshGitHub();
  }, [open]);

  const run = async (work: () => Promise<unknown>) => {
    setBusy(true);
    setError("");
    try {
      await work();
      setToken("");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : String(problem));
    } finally {
      setBusy(false);
    }
  };
  const submitToken = (event: FormEvent) => {
    event.preventDefault();
    void run(() => connectWithToken(token));
  };

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        useGitHub.setState({ dialogOpen: next });
        setError("");
        setToken("");
      }}
    >
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2">
            <HugeiconsIcon icon={GithubIcon} strokeWidth={1.75} className="size-5" />
            {status?.connected ? "GitHub" : t("github.connect")}
          </DialogTitle>
          <DialogDescription>
            {status?.connected
              ? t(SIGNED_IN[status.source ?? "token"], { login: status.login ?? "" })
              : t("github.dialog.about")}
          </DialogDescription>
        </DialogHeader>
        {status?.connected ? (
          <div className="flex flex-col gap-4">
            <div className="flex items-center justify-between gap-4 rounded-[10px] border p-4">
              <div>
                <p className="font-medium text-sm">{t("github.modelsMay")}</p>
                <p className="mt-1 text-muted-foreground text-sm">
                  {t("github.dialog.modelsMayHint", { access: t("settings.general.permissions.names.full") })}
                </p>
              </div>
              <Switch checked={modelsMayUse} onCheckedChange={setModelsMayUse} aria-label={t("github.modelsMay")} />
            </div>
            <Button
              type="button"
              variant="outline"
              className="self-start"
              disabled={busy}
              onClick={() => void run(disconnectGitHub)}
            >
              {t("settings.agents.claudeDesktop.disconnect")}
            </Button>
          </div>
        ) : (
          <div className="flex flex-col gap-3">
            {status?.code ? (
              <Way title={t("github.dialog.codeTitle")} text={t("github.dialog.codeHint")}>
                <CodeSignIn run={run} />
              </Way>
            ) : null}
            {status?.cli ? (
              <Way title={t("github.dialog.cliTitle")} text={t("github.dialog.cliHint")}>
                <Button
                  type="button"
                  className="self-start"
                  disabled={busy}
                  onClick={() => void run(connectWithCli)}
                >
                  {t("github.dialog.cliUse")}
                </Button>
              </Way>
            ) : null}
            <Way title={t("github.dialog.tokenTitle")} text={t("github.dialog.tokenHint")}>
              <form onSubmit={submitToken} className="flex flex-wrap items-center gap-2">
                <Input
                  type="password"
                  autoComplete="off"
                  spellCheck={false}
                  value={token}
                  onChange={(event) => setToken(event.target.value)}
                  placeholder="github_pat_…"
                  aria-label={t("github.dialog.tokenLabel")}
                  className="min-w-0 flex-1 font-mono"
                />
                <Button type="submit" variant="outline" disabled={busy || !token.trim()}>
                  {t("settings.connectors.connect")}
                </Button>
                <Button
                  type="button"
                  variant="link"
                  className="h-auto w-full justify-start px-0 text-muted-foreground"
                  onClick={() => status && openExternalLink(status.tokenUrl)}
                >
                  {t("github.dialog.tokenMake")}
                </Button>
              </form>
            </Way>
          </div>
        )}
        {error ? (
          <p role="alert" className="text-destructive text-sm">
            {error}
          </p>
        ) : null}
      </DialogContent>
    </Dialog>
  );
}
