// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { ComputerIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { Suspense, lazy, useState } from "react";
import { DropdownMenu, DropdownMenuContent, DropdownMenuSeparator, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { farComputer } from "@/lib/far-computer";

const ClipboardItems = lazy(() => import("./clipboard-items").then((module) => ({ default: module.ClipboardItems })));
const RunsOnItems = lazy(() => import("./runs-on-menu").then((module) => ({ default: module.RunsOnItems })));

/** Says on every page that the window works on another computer. Nothing at all while it does not. */
export function FarBadge() {
  const [open, setOpen] = useState(false);
  if (!farComputer) return null;
  return (
    <DropdownMenu
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (next) void import("./store").then((store) => store.lookAtComputers());
      }}
    >
      <DropdownMenuTrigger asChild={true}>
        <button
          type="button"
          data-far-badge=""
          className="mx-2 mb-1 flex h-8 min-w-0 items-center gap-2 rounded-[8px] bg-switched-on/12 px-2.5 text-left text-switched-on text-ui-13 transition-colors hover:bg-switched-on/18 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          <HugeiconsIcon icon={ComputerIcon} strokeWidth={1.75} className="size-4 shrink-0" />
          <span className="min-w-0 flex-1 truncate">{farComputer.name}</span>
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent side="top" align="start" className="pill-menu-items w-72">
        <Suspense fallback={null}>
          <ClipboardItems computer={farComputer} />
          <DropdownMenuSeparator />
          <RunsOnItems />
        </Suspense>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
