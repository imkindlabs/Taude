// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type ReactElement, useEffect, useRef } from "react";
import { useT } from "@/i18n";

/** The guess stands where the typed text will: grey, with the key that takes it. */
export function NextMessage({
  id,
  text,
  onTake,
  onKey,
}: { id: string; text: string; onTake: () => void; onKey: (event: KeyboardEvent) => void }): ReactElement {
  const t = useT();
  const ref = useRef<HTMLDivElement>(null);
  // Before the message box's own keys, and only while a guess stands in it.
  useEffect(() => {
    const editor = ref.current?.parentElement;
    editor?.addEventListener("keydown", onKey, true);
    return () => editor?.removeEventListener("keydown", onKey, true);
  }, [onKey]);
  return (
    <div
      ref={ref}
      className="unsloth-composer-guess pointer-events-none absolute inset-y-0 start-0 flex max-w-full items-start gap-2 py-1 ps-0.5 text-ui-15 font-[450] leading-6"
    >
      <span id={id} className="sr-only" role="status">
        {t("settings.chat.nextMessageHint", { text })}
      </span>
      <span aria-hidden={true} dir="auto" className="min-w-0 truncate text-muted-foreground">
        {text}
      </span>
      <button
        type="button"
        tabIndex={-1}
        aria-hidden={true}
        // The box keeps the focus, so the next key goes on writing.
        onMouseDown={(event) => event.preventDefault()}
        onClick={onTake}
        className="pointer-events-auto mt-0.5 shrink-0 cursor-pointer rounded-[5px] border px-1.5 text-muted-foreground text-ui-11 leading-[18px] transition-colors hover:bg-wash-5 hover:text-foreground"
      >
        Tab
      </button>
    </div>
  );
}
