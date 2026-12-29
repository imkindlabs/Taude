// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";

import { useAui } from "@assistant-ui/react";
import { HugeiconsIcon } from "@hugeicons/react";
import {
  type FC,
  type RefObject,
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import { createPortal } from "react-dom";

import {
  type Box,
  Mark,
  SURFACE,
} from "@/features/browser/annotate-parts";
import { panelViewsAvailable } from "@/features/browser";
import { QuoteNote } from "@/components/assistant-ui/quote-note";
import { takeWholeFormulas, textWithFormulas } from "@/features/chat/quotes/passage-text";
import { paintPassages } from "@/features/chat/quotes/quote-paint";
import { normalizeQuoteText } from "@/features/chat/quotes/quote-prompt";
import { useInDetachedChat } from "@/features/chat/runtime-provider";
import { askInSideChat } from "@/features/chat/side-chat-return";
import {
  EMPTY_QUOTES,
  liveQuoteRange,
  useSelectionQuotes,
} from "@/features/chat/quotes/selection-quotes-store";
import {
  readSelectionNext,
  takeReadSelection,
} from "@/features/chat/voice/read-aloud-selection";
import { useVoiceSettingsStore } from "@/features/settings/stores/voice-settings-store";
import { useT } from "@/i18n";
import { ReadAloudIcon } from "@/lib/action-bar-icons";
import { MicIcon } from "@/lib/mic-icon";
import { cn } from "@/lib/utils";

const REPLY_SELECTOR = ".aui-assistant-message-content";
const EDITABLE_SELECTOR =
  "textarea, input, select, button, [contenteditable]:not([contenteditable='false'])";
const ANNOTATE_UI = "[data-annotate-ui]";
const GAP = 8;
const PAD = 5;

type Picked = { text: string; range: Range };

export function pickReplySelection(
  viewport: Element,
  selection: Selection | null,
): Picked | null {
  if (!selection || selection.isCollapsed || selection.rangeCount !== 1) {
    return null;
  }
  const selected = selection.getRangeAt(0);
  // A whole-paragraph selection ends inside the next block, often a tool row's button.
  const texts = selectedTextNodes(selected).filter(
    (text) => !text.parentElement?.closest(EDITABLE_SELECTOR),
  );
  const first = texts[0];
  const last = texts.at(-1);
  const reply = first?.parentElement?.closest(REPLY_SELECTOR);
  if (
    !first ||
    !last ||
    !reply ||
    !viewport.contains(reply) ||
    !reply.contains(last)
  ) {
    return null;
  }
  const range = document.createRange();
  range.setStart(
    first,
    first === selected.startContainer ? selected.startOffset : 0,
  );
  range.setEnd(
    last,
    last === selected.endContainer ? selected.endOffset : last.length,
  );
  takeWholeFormulas(range);
  if (
    range.compareBoundaryPoints(Range.START_TO_START, selected) !== 0 ||
    range.compareBoundaryPoints(Range.END_TO_END, selected) !== 0
  ) {
    selection.removeAllRanges();
    selection.addRange(range);
  }
  const text = normalizeQuoteText(textWithFormulas(range) ?? selection.toString());
  return text ? { text, range: range.cloneRange() } : null;
}

function isVisibleIn(rect: DOMRect, bounds: DOMRect): boolean {
  return (
    rect.bottom > bounds.top &&
    rect.top < bounds.bottom &&
    rect.width + rect.height > 0
  );
}

function selectedTextNodes(range: Range): Text[] {
  const common = range.commonAncestorContainer;
  if (common.nodeType === Node.TEXT_NODE) {
    return (common as Text).data.trim() ? [common as Text] : [];
  }
  const texts: Text[] = [];
  const walker = document.createTreeWalker(common, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const text = node as Text;
    if (
      range.intersectsNode(text) &&
      text.data.trim() &&
      !(text === range.endContainer && range.endOffset === 0) &&
      !(text === range.startContainer && range.startOffset >= text.length)
    ) {
      texts.push(text);
    }
  }
  return texts;
}

// Not range.getClientRects(): a triple-click range also reports the next block's element box.
function textRects(range: Range): DOMRect[] {
  const rects: DOMRect[] = [];
  for (const text of selectedTextNodes(range)) {
    // A formula's hidden twin, for screen readers.
    if (text.parentElement?.closest(".katex-mathml")) {
      continue;
    }
    const piece = document.createRange();
    piece.selectNodeContents(text);
    if (text === range.startContainer) {
      piece.setStart(text, range.startOffset);
    }
    if (text === range.endContainer) {
      piece.setEnd(text, range.endOffset);
    }
    for (const rect of piece.getClientRects()) {
      if (rect.width > 0) {
        rects.push(rect);
      }
    }
  }
  return rects;
}

function markBox(range: Range, viewport: HTMLElement): Box | null {
  // The passage's last line: the bubble sits at its end and the form opens under it.
  const last = textRects(range).at(-1);
  if (!last) {
    return null;
  }
  const origin = viewport.getBoundingClientRect();
  const { left, top, right, bottom } = last;
  return {
    left: left - origin.left + viewport.scrollLeft - PAD,
    top: top - origin.top + viewport.scrollTop - PAD,
    width: right - left + PAD * 2,
    height: bottom - top + PAD * 2,
  };
}

function place(el: HTMLElement, anchor: DOMRect, bounds: DOMRect): void {
  const width = el.offsetWidth;
  const height = el.offsetHeight;
  let top = anchor.top - height - GAP;
  if (top < bounds.top + 4) {
    top = anchor.bottom + GAP;
  }
  const left = Math.min(
    Math.max(anchor.left, GAP),
    window.innerWidth - width - GAP,
  );
  el.style.left = `${Math.round(left)}px`;
  el.style.top = `${Math.round(top)}px`;
}

export const SelectionQuoteLayer: FC<{
  threadKey: string;
  viewportRef: RefObject<HTMLElement | null>;
}> = ({ threadKey, viewportRef }) => {
  const t = useT();
  const [picked, setPicked] = useState<Picked | null>(null);
  const [, setFrame] = useState(0);
  const toolbarRef = useRef<HTMLDivElement>(null);
  const noteRef = useRef<HTMLDivElement>(null);
  const listeningRef = useRef(false);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const quotes = useSelectionQuotes(
    (s) => s.byThread[threadKey] ?? EMPTY_QUOTES,
  );
  const editingId = useSelectionQuotes((s) =>
    s.editing?.threadKey === threadKey ? s.editing.id : null,
  );
  const editing = editingId
    ? quotes.find((quote) => quote.id === editingId)
    : undefined;
  const editingRange = editing ? liveQuoteRange(editing.id) : null;

  // biome-ignore lint/correctness/useExhaustiveDependencies: a thread switch drops the offer.
  useEffect(() => setPicked(null), [threadKey]);

  // Keyed by editor session (a new object per opening): a reopen starts from the stored comment.
  const session = useSelectionQuotes((s) => s.editing);
  const [typed, setTyped] = useState<{ session: object; text: string } | null>(
    null,
  );
  const draft =
    typed && typed.session === session ? typed.text : (editing?.comment ?? "");
  const setDraft = useCallback(
    (text: string) => {
      if (session) {
        setTyped({ session, text });
      }
    },
    [session],
  );
  const speak = session?.threadKey === threadKey && session.speak === true;
  // Layout effect: the first keystroke after Quote must land in the form.
  useLayoutEffect(() => {
    if (editingId) {
      inputRef.current?.focus();
    }
  }, [editingId]);

  const threadKeyRef = useRef(threadKey);
  threadKeyRef.current = threadKey;
  // An editor left open by a thread switch or a page change would reopen, focused, on return.
  useEffect(
    () => () => {
      const store = useSelectionQuotes.getState();
      if (store.editing?.threadKey === threadKey) {
        store.openEditor(null);
      }
    },
    [threadKey],
  );

  const closeEditor = useCallback(() => {
    const store = useSelectionQuotes.getState();
    const open = store.editing;
    if (open?.threadKey !== threadKey) {
      return;
    }
    // Escape: a passage just picked goes, one with a reply keeps the reply it had.
    if (store.byThread[threadKey]?.some((quote) => quote.id === open.id && quote.fresh)) {
      store.remove(threadKey, open.id);
    } else {
      store.openEditor(null);
    }
  }, [threadKey]);

  const saveComment = useCallback(() => {
    if (editingId) {
      useSelectionQuotes.getState().setComment(threadKey, editingId, draft);
      useSelectionQuotes.getState().openEditor(null);
    }
  }, [draft, editingId, threadKey]);

  useEffect(() => {
    let pointerActive = false;
    let timer = 0;
    const evaluate = () => {
      const viewport = viewportRef.current;
      setPicked(
        viewport ? pickReplySelection(viewport, document.getSelection()) : null,
      );
    };
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target;
      if (target instanceof Node && toolbarRef.current?.contains(target)) {
        return;
      }
      if (target instanceof Element && target.closest(ANNOTATE_UI)) {
        return;
      }
      saveRef.current();
      // Only a press in this thread can make a selection here; a click in Settings or another pane
      // must not re-offer an older selection left in the chat behind it.
      pointerActive =
        target instanceof Node &&
        Boolean(viewportRef.current?.contains(target));
      setPicked(null);
    };
    const onPointerUp = () => {
      if (!pointerActive) {
        return;
      }
      pointerActive = false;
      // After the browser settles a double or triple click's selection.
      window.clearTimeout(timer);
      timer = window.setTimeout(evaluate, 0);
    };
    const onSelectionChange = () => {
      if (pointerActive) {
        return;
      }
      const active = document.activeElement;
      if (
        active instanceof HTMLTextAreaElement ||
        active instanceof HTMLInputElement
      ) {
        setPicked(null);
        return;
      }
      window.clearTimeout(timer);
      timer = window.setTimeout(evaluate, 150);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape" || event.isComposing) {
        return;
      }
      setPicked(null);
      // Only this thread's open editor owns Escape; other dialogs and panes keep theirs.
      if (
        useSelectionQuotes.getState().editing?.threadKey ===
        threadKeyRef.current
      ) {
        event.stopPropagation();
        closeRef.current();
      }
    };
    document.addEventListener("pointerdown", onPointerDown, true);
    document.addEventListener("pointerup", onPointerUp, true);
    document.addEventListener("selectionchange", onSelectionChange);
    // Keyboard focus leaving the form keeps the comment too, before a Send it may reach.
    const onFocusIn = (event: FocusEvent) => {
      const target = event.target;
      if (!(target instanceof Element && target.closest(ANNOTATE_UI))) {
        saveRef.current();
      }
    };
    document.addEventListener("keydown", onKeyDown, true);
    document.addEventListener("focusin", onFocusIn, true);
    return () => {
      document.removeEventListener("focusin", onFocusIn, true);
      window.clearTimeout(timer);
      document.removeEventListener("pointerdown", onPointerDown, true);
      document.removeEventListener("pointerup", onPointerUp, true);
      document.removeEventListener("selectionchange", onSelectionChange);
      document.removeEventListener("keydown", onKeyDown, true);
    };
  }, [viewportRef]);

  // For the document listeners, which outlive renders.
  const saveRef = useRef(saveComment);
  const closeRef = useRef(closeEditor);
  useLayoutEffect(() => {
    saveRef.current = () => {
      // What is being said would be lost with the box.
      if (listeningRef.current) {
        return;
      }
      if (useSelectionQuotes.getState().editing?.threadKey === threadKey) {
        saveComment();
      }
    };
    closeRef.current = closeEditor;
  });

  const tracking = picked !== null || quotes.length > 0;
  useEffect(() => {
    if (!tracking) {
      return;
    }
    let raf = 0;
    const bump = () => {
      if (raf) {
        return;
      }
      raf = requestAnimationFrame(() => {
        raf = 0;
        setFrame((frame) => frame + 1);
      });
    };
    window.addEventListener("scroll", bump, { capture: true, passive: true });
    window.addEventListener("resize", bump);
    const viewport = viewportRef.current;
    const observer = viewport ? new ResizeObserver(bump) : null;
    if (viewport) {
      observer?.observe(viewport);
    }
    return () => {
      cancelAnimationFrame(raf);
      observer?.disconnect();
      window.removeEventListener("scroll", bump, true);
      window.removeEventListener("resize", bump);
    };
  }, [tracking, viewportRef]);

  // Every render: setFrame re-renders on scroll and the anchor is a live range.
  useLayoutEffect(() => {
    const el = toolbarRef.current;
    const range = picked?.range;
    const bounds = viewportRef.current?.getBoundingClientRect();
    if (!el || !range || !bounds) {
      return;
    }
    const first = textRects(range)[0] ?? range.getBoundingClientRect();
    // Hidden while something covers the passage (Settings, a dialog, another pane).
    const hit = document.elementFromPoint(
      first.left + 1,
      first.top + first.height / 2,
    );
    const visible =
      isVisibleIn(range.getBoundingClientRect(), bounds) &&
      Boolean(hit && viewportRef.current?.contains(hit));
    el.style.visibility = visible ? "visible" : "hidden";
    if (visible) {
      place(el, first, bounds);
    }
  });

  // Where the toolbar stood, and never off the chat while the passage scrolls by.
  useLayoutEffect(() => {
    const el = noteRef.current;
    const bounds = viewportRef.current?.getBoundingClientRect();
    if (!el || !editingRange || !bounds) {
      return;
    }
    place(el, textRects(editingRange)[0] ?? editingRange.getBoundingClientRect(), bounds);
    const top = Number.parseFloat(el.style.top);
    const lowest = bounds.bottom - el.offsetHeight - GAP;
    el.style.top = `${Math.round(Math.max(bounds.top + GAP, Math.min(top, lowest)))}px`;
  });

  // biome-ignore lint/correctness/useExhaustiveDependencies: painted again when a passage is added, opened or removed.
  useEffect(
    () =>
      paintPassages(threadKey, {
        open: editingRange,
        quoted: quotes.flatMap((quote) => {
          const range = quote.id === editingId ? null : liveQuoteRange(quote.id);
          return range ? [range] : [];
        }),
      }),
    [threadKey, quotes, editingId],
  );

  const aui = useAui();
  const ttsEnabled = useVoiceSettingsStore((s) => s.ttsEnabled);
  // The reply's own Read aloud, so its voice routing applies; the adapter swaps in the selection.
  const readAloud = useCallback(() => {
    if (!picked) {
      return;
    }
    const start = picked.range.startContainer;
    const id = (
      start.nodeType === Node.ELEMENT_NODE
        ? (start as Element)
        : start.parentElement
    )
      ?.closest("[data-message-id]")
      ?.getAttribute("data-message-id");
    if (!id) {
      return;
    }
    readSelectionNext(picked.text);
    try {
      aui.thread().message({ id }).speak();
    } catch {
      takeReadSelection();
    }
    setPicked(null);
  }, [aui, picked]);

  const inSideChat = useInDetachedChat();
  const askPickedInSideChat = useCallback(() => {
    if (!picked) {
      return;
    }
    askInSideChat(picked.text);
    document.getSelection()?.removeAllRanges();
    setPicked(null);
  }, [picked]);

  const quotePicked = useCallback((speakNote: boolean) => {
    if (!picked) {
      return;
    }
    const store = useSelectionQuotes.getState();
    const id = store.add(threadKey, picked.text, picked.range, true);
    store.openEditor({ threadKey, id, speak: speakNote });
    document.getSelection()?.removeAllRanges();
    setPicked(null);
  }, [picked, threadKey]);

  const viewport = viewportRef.current;
  const button =
    "flex h-7 cursor-pointer items-center whitespace-nowrap rounded-md px-2.5 transition-colors hover:bg-accent focus-visible:bg-accent focus-visible:outline-none";

  return (
    <>
      {viewport
        ? createPortal(
            // In the scroller: marks scroll with the reply and stay under the composer.
            <div className="aui-selection-annotations pointer-events-none absolute top-0 left-0 z-20 size-0 overflow-visible">
              {quotes.map((quote, index) => {
                const range = quote.id === editingId ? null : liveQuoteRange(quote.id);
                const box = range ? markBox(range, viewport) : null;
                return box ? (
                  <Mark
                    key={quote.id}
                    outline={false}
                    compact={true}
                    box={box}
                    number={index + 1}
                    label={
                      quote.comment ||
                      t("chatComposer.quotes.editQuote", { index: index + 1 })
                    }
                    onOpen={() => {
                      saveRef.current();
                      useSelectionQuotes
                        .getState()
                        .openEditor({ threadKey, id: quote.id });
                    }}
                  />
                ) : null;
              })}
            </div>,
            viewport,
          )
        : null}
      {editing && editingRange
        ? createPortal(
            <div
              key={editing.id}
              ref={noteRef}
              data-annotate-ui=""
              role="dialog"
              aria-label={t("chatComposer.quotes.toolbar")}
              className={cn(
                "fixed z-50 w-[min(calc(24rem*var(--ui-space-scale,1)),calc(100vw-1rem))] animate-in rounded-xl p-3 fade-in-0 zoom-in-95 duration-150",
                SURFACE,
              )}
            >
              <QuoteNote
                text={editing.text}
                draft={draft}
                onDraft={setDraft}
                onSave={saveComment}
                speak={speak}
                listeningRef={listeningRef}
                inputRef={inputRef}
              />
            </div>,
            document.body,
          )
        : null}
      {picked && !editing
        ? createPortal(
            <div
              ref={toolbarRef}
              role="toolbar"
              aria-label={t("chatComposer.quotes.toolbar")}
              className={cn(
                "unsloth-selection-toolbar fixed z-50 flex items-center gap-0.5 rounded-lg p-1 text-sm",
                SURFACE,
              )}
              style={{ left: 0, top: 0, visibility: "hidden" }}
              // Keeps the page selection alive through the click.
              onPointerDown={(event) => event.preventDefault()}
              onMouseDown={(event) => event.preventDefault()}
            >
              {!inSideChat && panelViewsAvailable() ? (
                <button type="button" data-ask-in-side-chat="" className={button} onClick={askPickedInSideChat}>
                  {t("chatComposer.quotes.askInSideChat")}
                </button>
              ) : null}
              <button type="button" data-quote-pick="" className={button} onClick={() => quotePicked(false)}>
                {t("chatComposer.quotes.addToChat")}
              </button>
              <button
                type="button"
                aria-label={t("chatExtras.quoteAndSpeak")}
                title={t("chatExtras.quoteAndSpeak")}
                className={cn(button, "w-7 justify-center px-0")}
                onClick={() => quotePicked(true)}
              >
                <MicIcon className="size-4" />
              </button>
              {ttsEnabled ? (
                <button
                  type="button"
                  aria-label={t("messageActions.readAloud")}
                  title={t("messageActions.readAloud")}
                  className={cn(button, "w-7 justify-center px-0")}
                  onClick={readAloud}
                >
                  <HugeiconsIcon icon={ReadAloudIcon} strokeWidth={1.75} className="size-4" />
                </button>
              ) : null}
            </div>,
            document.body,
          )
        : null}
    </>
  );
};
