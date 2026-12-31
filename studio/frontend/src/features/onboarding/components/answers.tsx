// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type KeyboardEvent, type ReactElement, type ReactNode, useEffect, useRef, useState } from "react";
import { ShortcutKbd } from "@/components/ui/shortcut-kbd";
import { cn } from "@/lib/utils";

const ANSWER = "[data-answer]";
/** A double click on the last question must not answer this one too. */
const SETTLE_MS = 350;

export type Answer = {
  id: string;
  icon: ReactNode;
  title: string;
  text: string;
  /** Beside the title, such as the size of a download. */
  note?: string;
  onPick: () => void;
};

/** One question, a few answers under each other. A click, Enter on the lit one or its number answers it. */
export function Answers({ label, answers }: { label: string; answers: Answer[] }): ReactElement {
  const listRef = useRef<HTMLDivElement>(null);
  const [lit, setLit] = useState(0);
  const settled = useRef(false);
  const pick = (answer: Answer) => {
    if (settled.current) answer.onPick();
  };
  const first = answers[0]?.id;

  useEffect(() => {
    listRef.current?.querySelector<HTMLElement>(ANSWER)?.focus({ preventScroll: true });
    settled.current = false;
    const timer = window.setTimeout(() => {
      settled.current = true;
    }, SETTLE_MS);
    return () => window.clearTimeout(timer);
  }, [first]);

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    const rows = [...event.currentTarget.querySelectorAll<HTMLElement>(ANSWER)];
    const step = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
    if (step !== 0) {
      event.preventDefault();
      rows[(lit + step + rows.length) % rows.length]?.focus();
      return;
    }
    const answer = /^[1-9]$/.test(event.key) ? answers[Number(event.key) - 1] : undefined;
    if (!answer) return;
    event.preventDefault();
    pick(answer);
  };

  return (
    <div ref={listRef} role="group" aria-label={label} onKeyDown={onKeyDown} className="flex flex-col gap-2">
      {answers.map((answer, index) => (
        <button
          key={answer.id}
          type="button"
          data-answer=""
          onFocus={() => setLit(index)}
          onPointerMove={() => setLit(index)}
          onClick={() => pick(answer)}
          className={cn(
            "flex w-full cursor-pointer items-center gap-3.5 rounded-lg border px-4 py-3 text-start outline-none transition-colors",
            lit === index ? "border-switched-on bg-switched-on/10" : "border-border",
          )}
        >
          <span className="flex size-6 shrink-0 items-center justify-center">{answer.icon}</span>
          <span className="min-w-0 flex-1">
            <span className="flex items-baseline gap-2">
              <span className="truncate font-medium text-ui-15">{answer.title}</span>
              {answer.note ? <span className="shrink-0 text-muted-foreground text-xs">{answer.note}</span> : null}
            </span>
            <span className="mt-0.5 block text-muted-foreground text-ui-13 leading-snug">{answer.text}</span>
          </span>
          <ShortcutKbd className={cn("text-xs", lit === index ? "text-foreground" : "text-muted-foreground")}>
            {index + 1}
          </ShortcutKbd>
        </button>
      ))}
    </div>
  );
}
