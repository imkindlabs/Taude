// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ArrowDown02Icon, ArrowUp02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { DropdownMenuItem } from "@/components/ui/dropdown-menu";
import { type TranslationKey, translate, useT } from "@/i18n";
import { toast } from "@/lib/toast";
import { shareClipboard } from "./api";

const PROBLEMS: Record<string, TranslationKey> = {
  clipboard_private: "computers.clipboard.private",
  clipboard_empty: "computers.clipboard.empty",
  clipboard_long: "computers.clipboard.long",
  clipboard_busy: "computers.clipboard.busy",
  clipboard_off: "computers.clipboard.off",
  clipboard_old: "computers.clipboard.old",
  unreachable: "computers.clipboard.unreachable",
};

async function share(computer: { id: string; name: string }, way: "send" | "get"): Promise<void> {
  const name = computer.name;
  try {
    await shareClipboard(computer.id, way);
    toast.success(translate(way === "send" ? "computers.clipboard.sent" : "computers.clipboard.got", { name }));
  } catch (problem) {
    const code = problem instanceof Error ? problem.message : "";
    toast.error(translate(PROBLEMS[code] ?? "computers.problem.failed", { name }));
  }
}

/** Takes copied text to another computer and back, for any menu. */
export function ClipboardItems({ computer }: { computer: { id: string; name: string } }) {
  const t = useT();
  return (
    <>
      <DropdownMenuItem onSelect={() => void share(computer, "send")} className="gap-2.5">
        <HugeiconsIcon icon={ArrowUp02Icon} strokeWidth={1.75} className="size-4 shrink-0 text-muted-foreground" />
        {t("computers.clipboard.send", { name: computer.name })}
      </DropdownMenuItem>
      <DropdownMenuItem onSelect={() => void share(computer, "get")} className="gap-2.5">
        <HugeiconsIcon icon={ArrowDown02Icon} strokeWidth={1.75} className="size-4 shrink-0 text-muted-foreground" />
        {t("computers.clipboard.get", { name: computer.name })}
      </DropdownMenuItem>
    </>
  );
}
