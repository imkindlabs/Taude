// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { GithubIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FormEvent, type ReactElement, useEffect, useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Switch } from "@/components/ui/switch";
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

const HOW = { cli: "GitHub CLI", code: "a code", token: "a token" } as const;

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
  const [code, setCode] = useState<string | null>(null);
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
    <div className="flex items-center gap-3">
      <code className="rounded-md bg-muted px-3 py-2 font-mono text-lg tracking-widest">{code}</code>
      <Button type="button" variant="outline" size="sm" onClick={() => void copyToClipboard(code)}>
        Copy
      </Button>
      <span className="text-muted-foreground text-sm">Waiting for GitHub…</span>
    </div>
  ) : (
    <Button type="button" className="self-start" onClick={() => void start()}>
      Sign in with GitHub
    </Button>
  );
}

export function GitHubDialog(): ReactElement {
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
            {status?.connected ? "GitHub" : "Connect GitHub"}
          </DialogTitle>
          <DialogDescription>
            {status?.connected
              ? `Signed in as ${status.login} with ${status.source ? HOW[status.source] : "GitHub"}.`
              : "Push your work, open pull requests and create repositories from a code chat. Your sign-in stays on this computer, and models never see it."}
          </DialogDescription>
        </DialogHeader>
        {status?.connected ? (
          <div className="flex flex-col gap-4">
            <div className="flex items-center justify-between gap-4 rounded-[10px] border p-4">
              <div>
                <p className="font-medium text-sm">Models can use GitHub</p>
                <p className="mt-1 text-muted-foreground text-sm">
                  In code chats. Every commit, push and merge asks you first, unless you chose Full access.
                </p>
              </div>
              <Switch checked={modelsMayUse} onCheckedChange={setModelsMayUse} aria-label="Models can use GitHub" />
            </div>
            <Button
              type="button"
              variant="outline"
              className="self-start"
              disabled={busy}
              onClick={() => void run(disconnectGitHub)}
            >
              Disconnect
            </Button>
          </div>
        ) : (
          <div className="flex flex-col gap-3">
            {status?.code ? (
              <Way title="Sign in with a code" text="GitHub opens in your browser and asks for the code shown here.">
                <CodeSignIn run={run} />
              </Way>
            ) : null}
            {status?.cli ? (
              <Way
                title="Use GitHub CLI"
                text="GitHub CLI is installed on this computer. If you are signed in there, that is all you need."
              >
                <Button
                  type="button"
                  className="self-start"
                  disabled={busy}
                  onClick={() => void run(connectWithCli)}
                >
                  Use my GitHub CLI sign-in
                </Button>
              </Way>
            ) : null}
            <Way
              title="Paste a token"
              text="GitHub makes one for you with the right boxes already ticked. Choose which repositories it can reach."
            >
              <form onSubmit={submitToken} className="flex flex-wrap items-center gap-2">
                <Input
                  type="password"
                  autoComplete="off"
                  spellCheck={false}
                  value={token}
                  onChange={(event) => setToken(event.target.value)}
                  placeholder="github_pat_…"
                  aria-label="GitHub token"
                  className="min-w-0 flex-1 font-mono"
                />
                <Button type="submit" variant="outline" disabled={busy || !token.trim()}>
                  Connect
                </Button>
                <Button
                  type="button"
                  variant="link"
                  className="h-auto w-full justify-start px-0 text-muted-foreground"
                  onClick={() => status && openExternalLink(status.tokenUrl)}
                >
                  Create a token on GitHub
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
