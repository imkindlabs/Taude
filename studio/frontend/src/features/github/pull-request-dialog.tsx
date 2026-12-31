// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ArrowRight02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FormEvent, type ReactElement, type ReactNode, useEffect, useState } from "react";
import { SegmentedControl } from "@/components/segmented-control";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { Switch } from "@/components/ui/switch";
import { Textarea } from "@/components/ui/textarea";
import { rereadProject } from "@/features/chat/components/chat-files-menu";
import { openChanges } from "@/features/chat/components/git-common";
import { gitErrorText } from "@/features/chat/lib/git-actions";
import { type TranslationKey, useT } from "@/i18n";
import { openExternalLink } from "@/lib/open-link";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";
import { openGitHubDialog, useGitHub } from "./github-store";
import {
  closePullDialog,
  lookAtWork,
  mergePull,
  openPull,
  type Pull,
  type PullState,
  usePullDialog,
  type Work,
} from "./pull-requests";
import { PullFix } from "./pull-fix";
import { PULL_COLOR, PullHealth, PullLines, PullSign } from "./pull-sign";

const STATE_WORDS: Record<PullState, TranslationKey> = {
  open: "shell.pull.open",
  draft: "shell.pull.draft",
  merged: "shell.pull.merged",
  closed: "shell.pull.closed",
};

const WHY: Record<NonNullable<Work["why"]>, TranslationKey> = {
  no_github: "github.pull.noGithub",
  main: "github.pull.main",
  nothing_saved: "github.pull.nothingSaved",
  not_connected: "github.pull.notConnected",
};

export function PullRequestDialog(): ReactElement {
  const asked = usePullDialog((state) => state.asked);
  const connected = useGitHub((state) => Boolean(state.status?.connected));
  const [work, setWork] = useState<Work | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const t = useT();

  // biome-ignore lint/correctness/useExhaustiveDependencies: a new connection changes what the answer is
  useEffect(() => {
    if (!asked) return;
    const controller = new AbortController();
    setWork(null);
    setError(null);
    lookAtWork(asked.projectId, asked.threadId, controller.signal).then(setWork, (problem) => {
      if (!controller.signal.aborted) setError(problem);
    });
    return () => controller.abort();
  }, [asked, connected]);

  const run = async (act: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    try {
      await act();
    } catch (problem) {
      setError(problem);
    } finally {
      setBusy(false);
      rereadProject();
    }
  };

  if (!asked) return <></>;
  const { projectId, threadId, page } = asked;
  const pull = work?.ready ? undefined : work?.pull;
  const said = error ? gitErrorText(error, t) : null;
  return (
    <Dialog open={true} onOpenChange={(open) => !open && !busy && closePullDialog()}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>{pull ? t("shell.pull.label", { number: pull.number }) : t("github.pull.new")}</DialogTitle>
          <DialogDescription asChild={true}>
            <div>
              {pull ? (
                <Way from={pull.head} to={pull.base} repository={pull.repository} />
              ) : (
                <Way from={work?.branch} to={work?.base} repository={work?.repository} />
              )}
            </div>
          </DialogDescription>
        </DialogHeader>
        {!work && !error ? <Spinner className="my-6 self-center text-muted-foreground" /> : null}
        {work?.ready ? (
          <NewPull
            work={work}
            ready={work.ready}
            busy={busy}
            onCreate={(form) =>
              run(async () => {
                const made = await openPull(projectId, { ...form, base: work.base ?? "", head: work.head ?? "", thread_id: threadId });
                toast.success(`${t("shell.pull.label", { number: made.number })}: ${t(STATE_WORDS[made.state])}`);
                setWork({ ...work, ready: undefined, pull: made });
              })
            }
          />
        ) : null}
        {pull ? (
          <OpenedPull
            pull={pull}
            busy={busy}
            onMerge={(method) => run(async () => setWork({ ...work, repo: true, pull: await mergePull(projectId, pull, method) }))}
          />
        ) : null}
        {work && !work.ready && !pull ? (
          <>
            <p className="text-sm">{t(WHY[work.why ?? "no_github"])}</p>
            {work.why === "not_connected" ? (
              <DialogFooter>
                {page ? (
                  <Button type="button" variant="outline" onClick={() => openExternalLink(page)}>
                    {t("github.pull.openOnGithub")}
                  </Button>
                ) : null}
                <Button type="button" onClick={openGitHubDialog}>
                  {t("github.connect")}
                </Button>
              </DialogFooter>
            ) : null}
          </>
        ) : null}
        {said ? (
          <p role="alert" className="text-destructive text-sm">
            {[said.title, said.description].filter(Boolean).join(". ")}
          </p>
        ) : null}
      </DialogContent>
    </Dialog>
  );
}

function Way({ from, to, repository }: { from?: string; to?: string; repository?: string }): ReactNode {
  const t = useT();
  if (!from || !to) return repository ?? null;
  return (
    <span className="flex min-w-0 flex-wrap items-center gap-x-1.5 gap-y-1">
      <span className="sr-only">{t("github.pull.way", { from, to })}</span>
      <code aria-hidden={true} className="min-w-0 truncate rounded-md bg-muted px-1.5 py-0.5 text-foreground text-xs">{from}</code>
      <HugeiconsIcon icon={ArrowRight02Icon} strokeWidth={1.75} className="size-3.5 shrink-0 rtl:rotate-180" aria-hidden={true} />
      <code aria-hidden={true} className="min-w-0 truncate rounded-md bg-muted px-1.5 py-0.5 text-foreground text-xs">{to}</code>
      {repository ? <span className="min-w-0 truncate text-xs">{repository}</span> : null}
    </span>
  );
}

function seeChanges(): void {
  closePullDialog();
  openChanges("branch");
}

function NewPull({
  work,
  ready,
  busy,
  onCreate,
}: {
  work: Work;
  ready: NonNullable<Work["ready"]>;
  busy: boolean;
  onCreate: (form: { title: string; text: string; url: string; draft: boolean }) => void;
}) {
  const t = useT();
  const [title, setTitle] = useState(ready.title);
  const [text, setText] = useState(ready.text);
  const [draft, setDraft] = useState(false);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (title.trim() && !busy) onCreate({ title: title.trim(), text: text.trim(), url: ready.url, draft });
  };
  const notes = [
    ready.sends ? t("github.pull.sendsFirst", { branch: work.branch ?? "" }) : null,
    work.changed ? t("github.pull.uncommitted", { count: work.changed }) : null,
  ].filter(Boolean);
  return (
    <form onSubmit={submit} className="flex min-w-0 flex-col gap-3">
      <Input value={title} onChange={(event) => setTitle(event.target.value)} maxLength={250} aria-label={t("github.pull.title")} placeholder={t("github.pull.title")} autoFocus={true} />
      <Textarea
        value={text}
        onChange={(event) => setText(event.target.value)}
        aria-label={t("github.pull.text")}
        placeholder={t("github.pull.textOptional")}
        className="max-h-60 min-h-28"
      />
      <label className="flex cursor-pointer items-center justify-between gap-4 text-sm">
        <span>
          {t("shell.pull.draft")}
          <span className="block text-muted-foreground text-xs">{t("github.pull.draftHint")}</span>
        </span>
        <Switch checked={draft} onCheckedChange={setDraft} />
      </label>
      {notes.length > 0 ? <p className="text-muted-foreground text-xs">{notes.join(" ")}</p> : null}
      <DialogFooter className="items-center">
        <Button type="button" variant="ghost" onClick={seeChanges} className="gap-2 sm:mr-auto">
          {t("github.pull.seeChanges")} <PullLines added={work.added} removed={work.removed} />
        </Button>
        <Button type="submit" disabled={busy || !title.trim()}>
          {busy ? <Spinner className="size-4" /> : null}
          {t(ready.sends ? "github.pull.pushCreate" : "github.pull.create")}
        </Button>
      </DialogFooter>
    </form>
  );
}

function OpenedPull({ pull, busy, onMerge }: { pull: Pull; busy: boolean; onMerge: (method: "merge" | "squash") => void }) {
  const t = useT();
  const [asking, setAsking] = useState(false);
  const [method, setMethod] = useState<"merge" | "squash">("merge");
  const mayMerge = pull.state === "open" && pull.sha != null && !pull.conflicts;
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="flex flex-col gap-2">
        <p className="break-words font-medium">{pull.title}</p>
        <p className="flex items-center gap-2 text-sm">
          <PullSign pull={pull} className="size-4" />
          <span className={cn("font-medium", PULL_COLOR[pull.state])}>{t(STATE_WORDS[pull.state])}</span>
          <PullLines added={pull.added} removed={pull.removed} />
        </p>
        <PullHealth pull={pull} className="text-sm" />
        <PullFix pull={pull} onUse={closePullDialog} className="self-start" />
      </div>
      {asking && mayMerge ? (
        <div className="flex flex-col gap-3 rounded-[10px] border p-4">
          <p className="text-sm">
            {t("github.pull.goesInto", { base: pull.base ?? "", repository: pull.repository })}
          </p>
          <SegmentedControl<"merge" | "squash">
            value={method}
            options={[
              { value: "merge", label: t("github.pull.everyCommit") },
              { value: "squash", label: t("github.pull.oneCommit") },
            ]}
            onValueChange={setMethod}
            ariaLabel={t("github.pull.howToMerge")}
            size="compact"
            className="self-start"
          />
          <DialogFooter>
            <Button type="button" variant="outline" disabled={busy} onClick={() => setAsking(false)}>
              {t("common.cancel")}
            </Button>
            <Button type="button" disabled={busy} onClick={() => onMerge(method)}>
              {busy ? <Spinner className="size-4" /> : null}
              {t("github.pull.mergeInto", { base: pull.base ?? "" })}
            </Button>
          </DialogFooter>
        </div>
      ) : (
        <DialogFooter className="items-center">
          {pull.state === "merged" ? null : (
            <Button type="button" variant="ghost" onClick={seeChanges} className="sm:mr-auto">
              {t("github.pull.seeChanges")}
            </Button>
          )}
          <Button type="button" variant="outline" onClick={() => openExternalLink(pull.url)}>
            {t("github.pull.openOnGithub")}
          </Button>
          {mayMerge ? (
            <Button type="button" onClick={() => setAsking(true)}>
              {t("github.pull.merge")}
            </Button>
          ) : null}
        </DialogFooter>
      )}
    </div>
  );
}
