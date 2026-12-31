// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { MessagePrimitive, useAuiState } from "@assistant-ui/react";
import { HugeiconsIcon } from "@hugeicons/react";
import {
  type ComponentProps,
  type ReactNode,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from "react";
import { flushSync } from "react-dom";
import { useShallow } from "zustand/react/shallow";
import { useT } from "@/i18n";
import { ChevronUpStandardIcon } from "@/lib/chevron-icons";
import { furtherBack, movedOn, rangesFrom, startWith, stepsBefore } from "./answer-parts-window";
import {
  EARLIER_STEPS_SLOT,
  onWholeAnswersWanted,
  SHOW_STEP_EVENT,
  wholeAnswersWanted,
} from "./earlier-steps";
import { useAdjustForContentInsertedAbove, useThreadIsAtBottom } from "./use-intent-aware-autoscroll";

type PartComponents = NonNullable<ComponentProps<typeof MessagePrimitive.PartByIndex>["components"]>;
type Group = (props: { startIndex: number; endIndex: number; children?: ReactNode }) => ReactNode;

/** The parts of an answer, the earliest of a very long one behind a line. What the reader is looking at
 *  never changes under them: the line moves on only while they follow the end. */
export function AnswerParts({ components }: { components: PartComponents }) {
  const types = useAuiState(useShallow(({ message }) => message.parts.map((part) => part.type as string)));
  const isAtBottom = useThreadIsAtBottom();
  const adjustAbove = useAdjustForContentInsertedAbove();
  const whole = useSyncExternalStore(onWholeAnswersWanted, wholeAnswersWanted, () => false);
  const [start, setStart] = useState(() => movedOn(types, 0));
  const [wasWhole, setWasWhole] = useState(whole);
  if (whole !== wasWhole) {
    setWasWhole(whole);
    // Find was closed at something it found up here.
    if (!whole && !isAtBottom()) setStart(0);
  }
  const from = whole ? 0 : Math.min(start, types.length);

  // Earlier steps the reader asked for stay until they have been away from the end and come back to it.
  const asked = useRef<"at the end" | "further up" | null>(null);
  const kept = useRef<{ element: Element; top: number } | null>(null);
  const show = (line: HTMLElement, next: (types: readonly string[], from: number) => number) => {
    asked.current = isAtBottom() ? "at the end" : "further up";
    const element = line.nextElementSibling;
    if (element) kept.current = { element, top: element.getBoundingClientRect().top };
    setStart(next(types, from));
  };

  useLayoutEffect(() => {
    if (!isAtBottom()) {
      if (asked.current) asked.current = "further up";
      return;
    }
    if (asked.current === "at the end") return;
    asked.current = null;
    setStart((now) => movedOn(types, now));
  }, [types, isAtBottom]);

  // The earlier steps grow above what was there, which stays where it is.
  useLayoutEffect(() => {
    const was = kept.current;
    kept.current = null;
    if (was?.element.isConnected) adjustAbove(was.element.getBoundingClientRect().top - was.top);
  }, [start, adjustAbove]);

  const ranges = useMemo(() => rangesFrom(types, from), [types, from]);
  if (types.length === 0) {
    return <MessagePrimitive.Parts components={components} unstable_showEmptyOnNonTextEnd={false} />;
  }
  const { ToolGroup, ReasoningGroup } = components as unknown as { ToolGroup: Group; ReasoningGroup: Group };
  return (
    <>
      {from > 0 && (
        <EarlierSteps
          count={stepsBefore(types, from)}
          end={from - 1}
          onMore={(line) => show(line, furtherBack)}
          onStep={(line, part) => show(line, () => startWith(types, part))}
        />
      )}
      {ranges.map((range) => {
        if (range.type === "single") {
          return <MessagePrimitive.PartByIndex key={range.index} index={range.index} components={components} />;
        }
        const Range = range.type === "tools" ? ToolGroup : ReasoningGroup;
        return (
          <Range key={`${range.type}-${range.startIndex}`} startIndex={range.startIndex} endIndex={range.endIndex}>
            {Array.from({ length: range.endIndex - range.startIndex + 1 }, (_, at) => (
              <MessagePrimitive.PartByIndex
                key={range.startIndex + at}
                index={range.startIndex + at}
                components={components}
              />
            ))}
          </Range>
        );
      })}
    </>
  );
}

function EarlierSteps({
  count,
  end,
  onMore,
  onStep,
}: {
  count: number;
  end: number;
  onMore: (line: HTMLElement) => void;
  onStep: (line: HTMLElement, part: number) => void;
}) {
  const t = useT();
  const line = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    const element = line.current;
    if (!element) return;
    const showStep = (event: Event) => flushSync(() => onStep(element, (event as CustomEvent<number>).detail));
    element.addEventListener(SHOW_STEP_EVENT, showStep);
    return () => element.removeEventListener(SHOW_STEP_EVENT, showStep);
  }, [onStep]);
  return (
    <button
      ref={line}
      type="button"
      data-slot={EARLIER_STEPS_SLOT}
      // As a folded group of tool calls has them, for a jump to a step that is not there.
      data-chat-part-start={0}
      data-chat-part-end={end}
      onClick={(event) => onMore(event.currentTarget)}
      className="mb-3 flex min-h-5 cursor-pointer items-center gap-2 rounded-sm text-sm text-trace-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
    >
      <HugeiconsIcon icon={ChevronUpStandardIcon} strokeWidth={1.75} className="size-3.5" />
      {t("answerSteps.earlier", { count })}
    </button>
  );
}
