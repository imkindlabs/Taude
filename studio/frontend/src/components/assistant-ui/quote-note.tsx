// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { type RefObject, useEffect, useLayoutEffect, useRef } from "react";
import { ArrowUpIcon } from "lucide-react";
import { Passage } from "@/components/assistant-ui/passage";
import { useCommentDictation } from "@/features/browser/annotate-parts";
import { subscribeDictationLevel } from "@/features/chat/adapters/dictation-level";
import { useT } from "@/i18n";
import { MicIcon } from "@/lib/mic-icon";
import { cn } from "@/lib/utils";

const BUTTON =
  "flex size-[calc(28px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-colors hover:bg-accent hover:text-foreground focus-visible:bg-accent focus-visible:outline-none disabled:pointer-events-none disabled:opacity-40";

/** A quoted passage with a place for a reply to it, typed or spoken. */
export function QuoteNote({
  text,
  lines = 2,
  draft,
  onDraft,
  onSave,
  speak = false,
  autoFocus = false,
  listeningRef,
  inputRef,
}: {
  text: string;
  lines?: 2 | 6;
  draft: string;
  onDraft: (value: string) => void;
  onSave: () => void;
  /** Start listening as it opens. */
  speak?: boolean;
  autoFocus?: boolean;
  /** True while speech is still being written down, so nothing closes the box under it. */
  listeningRef?: RefObject<boolean>;
  inputRef?: RefObject<HTMLTextAreaElement | null>;
}) {
  const t = useT();
  const { listening, start, stop } = useCommentDictation(draft, onDraft);
  const own = useRef<HTMLTextAreaElement>(null);
  const input = inputRef ?? own;
  const micRef = useRef<HTMLButtonElement>(null);
  const saveOnceWritten = useRef(false);

  const opened = useRef({ start, speak, autoFocus });
  useEffect(() => {
    if (opened.current.autoFocus) input.current?.focus();
    if (opened.current.speak) opened.current.start();
  }, [input]);

  useLayoutEffect(() => {
    if (!listeningRef) return;
    listeningRef.current = listening;
    return () => {
      listeningRef.current = false;
    };
  }, [listening, listeningRef]);

  // The microphone's ring follows the voice.
  useEffect(() => {
    if (!listening) return;
    return subscribeDictationLevel((level) =>
      micRef.current?.style.setProperty("--voice", String(Math.min(1, Math.max(0, level)))),
    );
  }, [listening]);

  useEffect(() => {
    if (listening || !saveOnceWritten.current) return;
    saveOnceWritten.current = false;
    onSave();
  }, [listening, onSave]);

  const save = () => {
    if (!listening) return onSave();
    saveOnceWritten.current = true;
    stop();
  };

  return (
    <form
      className="flex min-w-0 flex-col gap-2"
      onSubmit={(event) => {
        event.preventDefault();
        event.stopPropagation();
        save();
      }}
    >
      <blockquote
        className={cn(
          "whitespace-pre-wrap break-words border-l-2 border-wash-20 pl-2.5 text-sm leading-snug text-muted-foreground",
          lines === 2 ? "line-clamp-2" : "line-clamp-6",
        )}
      >
        <Passage text={text} />
      </blockquote>
      <div className="flex items-end gap-1">
        <textarea
          ref={input}
          rows={1}
          value={draft}
          onChange={(event) => onDraft(event.target.value)}
          onKeyDown={(event) => {
            if (event.key !== "Enter" || event.shiftKey || event.nativeEvent.isComposing) return;
            event.preventDefault();
            save();
          }}
          placeholder={listening ? t("chatComposer.quoteNote.listening") : t("chatComposer.quotes.commentPlaceholder")}
          aria-label={t("chatComposer.quotes.commentPlaceholder")}
          className="max-h-32 min-w-0 flex-1 resize-none bg-transparent py-1 text-sm leading-snug outline-none [field-sizing:content] not-supports-[field-sizing:content]:h-14 placeholder:text-muted-foreground"
        />
        <button
          ref={micRef}
          type="button"
          aria-label={t(listening ? "browser.annotate.stopDictating" : "browser.annotate.dictate")}
          title={t(listening ? "browser.annotate.stopDictating" : "browser.annotate.dictate")}
          aria-pressed={listening}
          onClick={() => {
            if (listening) stop();
            else start();
            input.current?.focus();
          }}
          className={cn(BUTTON, listening && "quote-mic-listening text-switched-on hover:text-switched-on")}
        >
          <MicIcon className="size-4" />
        </button>
        <button type="submit" aria-label={t("chatComposer.quoteNote.add")} title={t("chatComposer.quoteNote.add")} className={cn(BUTTON, draft.trim() && "text-foreground")}>
          <ArrowUpIcon className="size-4" />
        </button>
      </div>
    </form>
  );
}
