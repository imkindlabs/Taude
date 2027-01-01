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
// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import { useChatPreferencesStore } from "@/features/chat/stores/chat-preferences-store";
// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import { useChatRuntimeStore } from "@/features/chat/stores/chat-runtime-store";
// eslint-disable-next-line no-restricted-imports -- this file is in the startup cycle; the chat barrel closes it.
import { foldIsActive } from "@/features/chat/utils/display-visibility";
import { useT } from "@/i18n";
import { ChevronUpStandardIcon } from "@/lib/chevron-icons";
import {
  ALONE,
  BLANK,
  furtherBack,
  joinSteps,
  movedOn,
  type PartRange,
  rangesFrom,
  startWith,
  stepsBefore,
} from "./answer-parts-window";
import {
  EARLIER_STEPS_SLOT,
  onWholeAnswersWanted,
  SHOW_STEP_EVENT,
  wholeAnswersWanted,
} from "./earlier-steps";
import { ReasoningText } from "./reasoning";
import { isBlankTextPart } from "./thinking-fold";
import { awaitsConfirmation, holdsOwnOutput, onlyPictures } from "./tool-fold-exemptions";
import { useAdjustForContentInsertedAbove, useThreadIsAtBottom } from "./use-intent-aware-autoscroll";

type PartComponents = NonNullable<ComponentProps<typeof MessagePrimitive.PartByIndex>["components"]>;
type Group = (props: { startIndex: number; endIndex: number; children?: ReactNode }) => ReactNode;

/** Up to here a thought is a title or a sentence, and needs no line that opens it. */
const SHORT_THOUGHT = 240;

/** What the parts count as while thoughts are part of the steps they led to; null where the view shows them apart. */
function useJoinedKinds(): string[] | null {
  const joined = useChatPreferencesStore(
    (state) =>
      state.thinkingVisibility !== "expanded" &&
      state.toolVisibility !== "expanded" &&
      !foldIsActive(state.foldToolActivityIntoThinking, state.toolVisibility),
  );
  const confirmations = useChatRuntimeStore((state) => state.toolConfirmations);
  return useAuiState(
    useShallow(({ message }) =>
      joined
        ? message.parts.map((part): string => {
            if (isBlankTextPart(part)) return BLANK;
            const alone = (holdsOwnOutput(part) && !onlyPictures(part)) || awaitsConfirmation(part, confirmations);
            return alone ? ALONE : part.type;
          })
        : null,
    ),
  );
}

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

  const kinds = useJoinedKinds();
  const live = useAuiState(({ message }) => message.status?.type === "running");
  const ranges = useMemo(
    () => (kinds ? joinSteps(rangesFrom(kinds, from), kinds, live) : rangesFrom(types, from)),
    [types, kinds, from, live],
  );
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
          const part = <MessagePrimitive.PartByIndex key={range.index} index={range.index} components={components} />;
          return kinds?.[range.index] === ALONE ? (
            <ToolGroup key={`tools-${range.index}`} startIndex={range.index} endIndex={range.index}>
              {part}
            </ToolGroup>
          ) : (
            part
          );
        }
        if (range.type === "steps") {
          return (
            <ToolGroup key={`tools-${range.startIndex}`} startIndex={range.startIndex} endIndex={range.endIndex}>
              {range.ranges.map((inner) =>
                inner.type === "thoughts" ? (
                  <ThoughtBetweenSteps key={`thoughts-${inner.startIndex}`} {...inner} Long={ReasoningGroup}>
                    <PartsOf range={inner} components={components} />
                  </ThoughtBetweenSteps>
                ) : (
                  <PartsOf key={`tools-${inner.type === "single" ? inner.index : inner.startIndex}`} range={inner} components={components} />
                ),
              )}
            </ToolGroup>
          );
        }
        const Range = range.type === "tools" ? ToolGroup : ReasoningGroup;
        return (
          <Range key={`${range.type}-${range.startIndex}`} startIndex={range.startIndex} endIndex={range.endIndex}>
            <PartsOf range={range} components={components} />
          </Range>
        );
      })}
    </>
  );
}

function PartsOf({ range, components }: { range: PartRange; components: PartComponents }) {
  const [start, end] = range.type === "single" ? [range.index, range.index] : [range.startIndex, range.endIndex];
  return Array.from({ length: end - start + 1 }, (_, at) => (
    <MessagePrimitive.PartByIndex key={start + at} index={start + at} components={components} />
  ));
}

/** Inside an opened run of steps a short thought is simply there, as the heading of what it led to. */
function ThoughtBetweenSteps({
  startIndex,
  endIndex,
  Long,
  children,
}: {
  startIndex: number;
  endIndex: number;
  Long: Group;
  children: ReactNode;
}) {
  const short = useAuiState(({ message }) => {
    let length = 0;
    for (const part of message.parts.slice(startIndex, endIndex + 1)) {
      length += part.type === "reasoning" ? part.text.trim().length : 0;
      if (length > SHORT_THOUGHT) return false;
    }
    return true;
  });
  if (!short) {
    return (
      <Long startIndex={startIndex} endIndex={endIndex}>
        {children}
      </Long>
    );
  }
  return <ReasoningText className="pt-0">{children}</ReasoningText>;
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
