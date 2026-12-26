// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { GithubIcon, SquareLock02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactElement, useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import {
  cloneRepository,
  type GitHubRepository,
  listRepositories,
  openGitHubDialog,
  refreshGitHub,
  useGitHub,
} from "./github-store";

/** "Open from GitHub": choose a repository, get a copy on this computer, start in it. */
export function CloneRepository({ onOpen }: { onOpen: (projectId: string) => Promise<void> }): ReactElement {
  const connected = useGitHub((state) => Boolean(state.status?.connected));
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [found, setFound] = useState<GitHubRepository[] | null>(null);
  const [copying, setCopying] = useState<string | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    void refreshGitHub();
  }, []);
  useEffect(() => {
    if (!open) return;
    let current = true;
    const timer = setTimeout(() => {
      listRepositories(query)
        .then((list) => {
          if (current) setFound(list);
        })
        .catch((problem: Error) => {
          if (current) setError(problem.message);
        });
    }, 250);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [open, query]);

  const copy = async (name: string) => {
    setCopying(name);
    setError("");
    try {
      const { projectId } = await cloneRepository(name);
      setOpen(false);
      await onOpen(projectId);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : String(problem));
    } finally {
      setCopying(null);
    }
  };

  return (
    <>
      <Button
        type="button"
        variant="outline"
        className="rounded-full px-5"
        onClick={() => (connected ? setOpen(true) : openGitHubDialog())}
      >
        <HugeiconsIcon icon={GithubIcon} strokeWidth={1.9} className="size-4" />
        {connected ? "Open from GitHub" : "Connect GitHub"}
      </Button>
      <Dialog open={open} onOpenChange={(next) => !copying && setOpen(next)}>
        <DialogContent className="sm:max-w-lg">
          <DialogHeader>
            <DialogTitle>Open from GitHub</DialogTitle>
            <DialogDescription>The repository is copied into the Bleep folder in your user folder.</DialogDescription>
          </DialogHeader>
          <Input
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Search your repositories"
            aria-label="Search your repositories"
          />
          <ul className="flex max-h-72 flex-col gap-0.5 overflow-y-auto" aria-label="Repositories">
            {found?.map((repo) => (
              <li key={repo.name}>
                <button
                  type="button"
                  disabled={copying !== null}
                  onClick={() => void copy(repo.name)}
                  className="flex w-full cursor-pointer items-center gap-2 rounded-[10px] px-3 py-2 text-start text-sm transition-colors hover:bg-wash-5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default"
                >
                  <span className="shrink-0 font-medium">{repo.name}</span>
                  {repo.private ? (
                    <HugeiconsIcon icon={SquareLock02Icon} strokeWidth={1.75} className="size-3.5 shrink-0" aria-label="Private" />
                  ) : null}
                  <span className="min-w-0 flex-1 truncate text-muted-foreground text-xs">
                    {copying === repo.name ? "Copying…" : repo.description}
                  </span>
                </button>
              </li>
            ))}
            {found?.length === 0 ? (
              <li className="px-3 py-2 text-muted-foreground text-sm">No repositories found.</li>
            ) : null}
            {found === null && !error ? <li className="px-3 py-2 text-muted-foreground text-sm">Loading…</li> : null}
          </ul>
          {error ? (
            <p role="alert" className="text-destructive text-sm">
              {error}
            </p>
          ) : null}
        </DialogContent>
      </Dialog>
    </>
  );
}
