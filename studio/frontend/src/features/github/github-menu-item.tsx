// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { GithubIcon, Settings02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactElement, useEffect } from "react";
import { afterPlusPanelCloses, PlusItemText, PlusSubContent } from "@/components/assistant-ui/plus-menu-parts";
import {
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuSub,
  DropdownMenuSubTrigger,
} from "@/components/ui/dropdown-menu";
import { MenuTickIcon } from "@/lib/tick-icon";
import { openGitHubDialog, refreshGitHub, setModelsMayUse, useGitHub } from "./github-store";

// Put in the message box for the user to read, change and send.
const ASKS = [
  { label: "Publish this folder", text: "Publish this folder to GitHub as a new private repository." },
  { label: "Commit and push", text: "Commit my changes with a clear message and push them to GitHub." },
  { label: "Open a pull request", text: "Put my changes on a new branch, push it and open a pull request." },
  { label: "Review pull requests", text: "Show me the open pull requests on GitHub and what still needs doing." },
] as const;

/** GitHub in the + menu: one row to connect, then what can be done with it. */
export function GitHubMenuItem({ ask }: { ask: (text: string) => void }): ReactElement {
  const status = useGitHub((state) => state.status);
  const on = useGitHub((state) => state.modelsMayUse);
  useEffect(() => {
    void refreshGitHub();
  }, []);
  const manage = () => afterPlusPanelCloses(openGitHubDialog);

  if (!status?.connected) {
    return (
      <DropdownMenuItem onSelect={manage}>
        <HugeiconsIcon icon={GithubIcon} strokeWidth={2} />
        <PlusItemText label="Connect GitHub" description="Push, pull requests, new repositories" />
      </DropdownMenuItem>
    );
  }
  return (
    <DropdownMenuSub>
      <DropdownMenuSubTrigger className={on ? "text-switched-on font-medium" : undefined}>
        <HugeiconsIcon icon={GithubIcon} strokeWidth={2} />
        <PlusItemText label="GitHub" description={status.login} />
      </DropdownMenuSubTrigger>
      <PlusSubContent className="unsloth-plus-menu w-[calc(248px*var(--ui-space-scale,1))]">
        <DropdownMenuItem
          className={on ? "relative text-switched-on font-medium" : "relative"}
          onSelect={(event) => {
            event.preventDefault();
            setModelsMayUse(!on);
          }}
        >
          Models can use GitHub
          {on ? <HugeiconsIcon icon={MenuTickIcon} strokeWidth={2} className="ms-auto text-switched-on" /> : null}
        </DropdownMenuItem>
        <DropdownMenuSeparator />
        {ASKS.map(({ label, text }) => (
          <DropdownMenuItem key={label} disabled={!on} onSelect={() => ask(text)}>
            {label}
          </DropdownMenuItem>
        ))}
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={manage}>
          <HugeiconsIcon icon={Settings02Icon} strokeWidth={2} />
          Account
        </DropdownMenuItem>
      </PlusSubContent>
    </DropdownMenuSub>
  );
}
