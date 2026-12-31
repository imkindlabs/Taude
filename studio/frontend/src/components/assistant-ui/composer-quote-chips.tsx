// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { Cancel01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { ReplyIcon } from "lucide-react";
import { type FC, useMemo, useState } from "react";
import { Passage } from "@/components/assistant-ui/passage";
import { QuoteNote } from "@/components/assistant-ui/quote-note";
import {
  type SelectionQuote,
  settledQuotes,
  useSelectionQuotes,
} from "@/features/chat/quotes/selection-quotes-store";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";

const ICON_BUTTON =
  "flex size-[calc(24px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-accent hover:text-foreground focus-visible:bg-accent focus-visible:outline-none";

const QuoteRow: FC<{ threadKey: string; quote: SelectionQuote; number: number | null }> = ({
  threadKey,
  quote,
  number,
}) => {
  const t = useT();
  const [draft, setDraft] = useState<string | null>(null);
  const open = draft !== null;
  const save = () => {
    if (draft !== null) useSelectionQuotes.getState().setComment(threadKey, quote.id, draft);
    setDraft(null);
  };
  return (
    <li
      className="quote-row min-w-0 rounded-md"
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !open || event.nativeEvent.isComposing) return;
        event.preventDefault();
        event.stopPropagation();
        setDraft(null);
      }}
    >
      <div className={cn("flex min-w-0 gap-2 pr-1 pl-2.5", open ? "items-start py-1.5" : "items-center")}>
        <span
          aria-hidden={true}
          className={cn("flex w-4 shrink-0 justify-center text-muted-foreground text-xs tabular-nums", open && "pt-0.5")}
        >
          {number ?? <ReplyIcon className="size-3.5" />}
        </span>
        {draft !== null ? (
          <div className="min-w-0 flex-1">
            <QuoteNote text={quote.text} lines={6} draft={draft} onDraft={setDraft} onSave={save} autoFocus={true} />
          </div>
        ) : (
          <button
            type="button"
            title={quote.comment ? `${quote.text}\n\n${quote.comment}` : quote.text}
            onClick={() => setDraft(quote.comment)}
            className="flex min-h-[calc(32px*var(--ui-space-scale,1))] min-w-0 flex-1 cursor-pointer items-center gap-2 text-left text-sm focus-visible:underline focus-visible:outline-none"
          >
            <span className={cn("truncate text-muted-foreground", quote.comment && "max-w-[50%] shrink-0")}>
              “<Passage text={quote.text.replace(/\s+/g, " ")} />”
            </span>
            {quote.comment ? <span className="min-w-0 truncate text-foreground">{quote.comment}</span> : null}
          </button>
        )}
        <button
          type="button"
          aria-label={t("chatComposer.quotes.remove")}
          title={t("chatComposer.quotes.remove")}
          onClick={() => useSelectionQuotes.getState().remove(threadKey, quote.id)}
          className={ICON_BUTTON}
        >
          <HugeiconsIcon icon={Cancel01Icon} strokeWidth={2} className="size-3.5" />
        </button>
      </div>
    </li>
  );
};

/** The passages you are replying to, one line each, above what you type. */
export const ComposerQuoteChips: FC<{ threadKey: string }> = ({ threadKey }) => {
  const t = useT();
  const all = useSelectionQuotes((s) => s.byThread[threadKey]);
  const quotes = useMemo(() => settledQuotes(all), [all]);
  if (quotes.length === 0) return null;
  const many = quotes.length > 1;
  return (
    <div className="aui-composer-quotes mb-[calc(0.5rem*var(--ui-space-scale,1))] w-full min-w-0 rounded-lg bg-wash-5">
      <ol className="max-h-[min(40dvh,calc(300px*var(--ui-space-scale,1)))] divide-y divide-border/60 overflow-y-auto">
        {quotes.map((quote, index) => (
          <QuoteRow key={quote.id} threadKey={threadKey} quote={quote} number={many ? index + 1 : null} />
        ))}
      </ol>
      {quotes.length > 2 ? (
        <div className="flex justify-end border-border/60 border-t px-1 py-0.5">
          <button
            type="button"
            onClick={() => useSelectionQuotes.getState().clear(threadKey)}
            className="cursor-pointer rounded-md px-2 py-0.5 text-muted-foreground text-xs transition-colors hover:text-foreground focus-visible:underline focus-visible:outline-none"
          >
            {t("chatComposer.quotes.removeAll")}
          </button>
        </div>
      ) : null}
    </div>
  );
};
