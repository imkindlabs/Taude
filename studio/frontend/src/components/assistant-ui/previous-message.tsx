// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { messageJumpInset } from "@/components/assistant-ui/message-jump";
import { threadTurns, turnOpenerIdAt } from "@/components/assistant-ui/thread-turns";
import { jumpToMessageIn } from "@/components/assistant-ui/turn-navigation";
import {
  useDetachThreadFromBottom,
  useIsThreadAtBottom,
} from "@/components/assistant-ui/use-intent-aware-autoscroll";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { cn } from "@/lib/utils";
import { useAui } from "@assistant-ui/react";
import { ArrowUpIcon } from "lucide-react";
import { type FC, useEffect, useState } from "react";

/** The message stands this far below the header, clear of the button, which stays for the one before. */
const ROOM_PX = 46;
/** Scrolled this far one way before it counts as reading that way. */
const TURN_PX = 24;

/** The person's message whose beginning went out of sight last at the top, or null at the first one. */
function messageBefore(
  viewport: HTMLElement,
  messages: readonly { readonly id: string; readonly role: string }[],
): string | null {
  // At the very top the first one stands in full view.
  if (viewport.scrollTop <= ROOM_PX) return null;
  const { openerIds } = threadTurns(messages);
  const line = viewport.getBoundingClientRect().top + messageJumpInset(viewport, false) + ROOM_PX - 8;
  let first: string | undefined;
  let found: string | undefined;
  for (const row of viewport.querySelectorAll<HTMLElement>("[data-message-id]")) {
    const id = row.dataset.messageId;
    if (!id) continue;
    first ??= id;
    if (row.getBoundingClientRect().top >= line) break;
    if (openerIds.includes(id)) found = id;
  }
  // Only the rows near the reader exist, so its own row may not.
  return found ?? turnOpenerIdAt(messages, messages.findIndex((message) => message.id === first) - 1) ?? null;
}

/** Whoever reads upwards is looking for something, and most often for what they said. */
export const PreviousMessage: FC<{ viewport: HTMLElement | null; className?: string }> = ({
  viewport,
  className,
}) => {
  const t = useT();
  const aui = useAui();
  const isAtBottom = useIsThreadAtBottom();
  const detachFromBottom = useDetachThreadFromBottom();
  const [offered, setOffered] = useState(false);

  useEffect(() => {
    if (!viewport) return;
    let top = viewport.scrollTop;
    let height = viewport.scrollHeight;
    let way = 0;
    let frame = 0;
    const look = () => {
      frame = 0;
      const moved = viewport.scrollTop - top;
      const grown = Math.abs(viewport.scrollHeight - height);
      top += moved;
      height = viewport.scrollHeight;
      // Rows that come and go above the reader shift the page without anybody scrolling.
      if (Math.abs(moved) <= grown + 1) return;
      way = moved * way < 0 ? moved : way + moved;
      if (way < -TURN_PX) setOffered(messageBefore(viewport, aui.thread().getState().messages) !== null);
      else if (way > TURN_PX) setOffered(false);
    };
    const onScroll = () => {
      frame ||= requestAnimationFrame(look);
    };
    viewport.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      viewport.removeEventListener("scroll", onScroll);
      cancelAnimationFrame(frame);
    };
  }, [viewport, aui]);

  const shown = offered && !isAtBottom;
  return (
    <div className={cn("pointer-events-none absolute inset-x-0 z-20 flex justify-center", className)}>
      <button
        type="button"
        data-previous-message=""
        tabIndex={shown ? 0 : -1}
        aria-hidden={!shown}
        onClick={() => {
          if (!viewport) return;
          const id = messageBefore(viewport, aui.thread().getState().messages);
          if (id) void jumpToMessageIn(viewport, id, detachFromBottom, undefined, ROOM_PX);
        }}
        className={cn(
          "flex h-[calc(28px*var(--ui-space-scale,1))] cursor-pointer items-center gap-[calc(6px*var(--ui-space-scale,1))] rounded-md bg-background ps-[calc(9px*var(--ui-space-scale,1))] pe-[calc(12px*var(--ui-space-scale,1))] text-ui-12p5 font-medium shadow-[0_0_0_0.5px_rgb(0_0_0/0.15)] transition-[opacity,translate,background-color] duration-150 hover:bg-accent focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring dark:bg-muted dark:shadow-[0_0_0_0.5px_rgb(255_255_255/0.2)] dark:hover:bg-accent",
          shown ? "pointer-events-auto" : "-translate-y-2 opacity-0",
        )}
      >
        <ArrowUpIcon strokeWidth={1.75} className="size-[calc(var(--ui-icon-size)*1.125)]" aria-hidden={true} />
        {t("turns.previousMessage")}
      </button>
    </div>
  );
};
