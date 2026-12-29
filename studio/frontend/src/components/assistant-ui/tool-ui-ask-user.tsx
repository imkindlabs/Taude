// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import {
  ToolFallback,
  ToolFallbackContent,
  ToolFallbackRoot,
  ToolFallbackTrigger,
} from "@/components/assistant-ui/tool-fallback";
import { useMessageMemo } from "@/components/assistant-ui/use-message-memo";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";
import {
  type AskUserChoice,
  askUserAnswers,
  askUserChoices,
  askUserDrafts,
  askUserJoined,
  askUserPicked,
  askUserReply,
  askUserShown,
  markAskUserLiteralReply,
  takeAskUserLiteralReply,
} from "@/features/chat";
import { COMPOSER_INPUT_SELECTOR, keyCaps, modEnterLabel } from "@/features/settings";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { Tick02Icon } from "@/lib/tick-icon";
import { cn } from "@/lib/utils";
import {
  type ToolCallMessagePartComponent,
  useAui,
  useAuiState,
} from "@assistant-ui/react";
import { MessageQuestionIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type KeyboardEvent, memo, useEffect, useMemo, useRef, useState } from "react";
import { toolArgText } from "./tool-arg-text";

function visibleComposerForm(): HTMLFormElement | undefined {
  return [
    ...document.querySelectorAll<HTMLFormElement>("form.aui-composer-root"),
  ].find(
    (element) =>
      element.offsetParent !== null &&
      !element.closest('[aria-hidden="true"], [inert]'),
  );
}

interface AskPart {
  toolCallId: string;
  args?: unknown;
  result?: unknown;
}

interface Asked {
  id: string;
  question: string;
  options: AskUserChoice[];
  multiple: boolean;
}

/** `picked` in the order of the options. Skipped is an answer too: nothing picked, nothing written. */
interface Given {
  picked: readonly number[];
  own: string;
  skipped?: boolean;
}

const NOTHING: Given = { picked: [], own: "" };

/** What was picked in a card that is not sent yet, for when its chat is opened again. */
const unsent = new Map<string, Record<string, Given>>();

function asked({ toolCallId, args }: AskPart): Asked {
  const said = args as { question?: unknown; options?: unknown; multiple?: unknown } | undefined;
  const question = toolArgText(said?.question)
    .split("\n")
    .map((line) => line.trim())
    .filter(Boolean)
    .join("\n");
  return { id: toolCallId, question, options: askUserChoices(said?.options), multiple: said?.multiple === true };
}

/** Sends a text as the user's next message, past commands and past what is being written, which comes back after it. */
function useReply(): { sent: string | null; reply: (text: string) => void } {
  const aui = useAui();
  const [sent, setSent] = useState<string | null>(null);

  useEffect(() => {
    if (sent === null) return;
    const timer = window.setTimeout(() => setSent(null), 2000);
    return () => window.clearTimeout(timer);
  }, [sent]);

  const reply = (option: string) => {
    const form = visibleComposerForm();
    if (!form) return;
    // aui.composer() inside a message is that message's edit composer, not the thread's.
    const composer = aui.thread().composer();
    const text = composer.getState().text;
    const threadId = aui.threadListItem().getState().id;
    const prior = askUserDrafts.get(form);
    const draft = prior?.threadId === threadId && prior.option === text ? prior.draft : text;
    const said = { threadId, option, draft };
    askUserDrafts.set(form, said);
    composer.setText(option);
    setSent(option);
    const submit = () => {
      if (composer.getState().text !== option) return;
      askUserDrafts.set(form, said);
      markAskUserLiteralReply(() => {
        if (askUserDrafts.get(form) !== said) return;
        askUserDrafts.delete(form);
        if (composer.getState().text === option) composer.setText(draft);
        setSent(null);
      });
      try {
        form.requestSubmit();
      } finally {
        takeAskUserLiteralReply();
      }
    };
    // The text arrives a frame or more after it was set, and one after that the composer has rendered it.
    const whenThere = (frames: number) =>
      requestAnimationFrame(() => {
        if (composer.getState().text === option) requestAnimationFrame(submit);
        else if (frames > 0) whenThere(frames - 1);
      });
    whenThere(60);
  };
  return { sent, reply };
}

const AskUserToolUIImpl: ToolCallMessagePartComponent = (props) => {
  const { result, status, toolCallId } = props;
  // Questions asked together are one card, drawn by the first of them.
  const parts = useMessageMemo(
    ({ parts: all }) =>
      all.filter(
        (part) =>
          part.type === "tool-call" &&
          part.toolName === "ask_user" &&
          (part.result === undefined || askUserShown(part.result)),
      ) as unknown as AskPart[],
    [],
    (a, b) => a.length === b.length && a.every((part, index) => part === b[index]),
  );
  if (status?.type !== "running" && result != null && !askUserShown(result)) {
    return <ToolFallback {...props} />;
  }
  if (parts[0]?.toolCallId !== toolCallId) return null;
  // Nothing to read yet: a line like any other step that is still being written.
  if (parts[0].result === undefined && !asked(parts[0]).question) return <ToolFallback {...props} />;
  return <Questions parts={parts} />;
};

function Questions({ parts }: { parts: readonly AskPart[] }) {
  const questions = useMemo(() => parts.map(asked), [parts]);
  const threadRunning = useAuiState(({ thread }) => thread.isRunning);
  const dictating = useAuiState(
    ({ thread }) => thread.composer.dictation != null,
  );
  const answer = useAuiState(({ thread, message }) => {
    const index = thread.messages.findIndex((m) => m.id === message.id);
    const next = index >= 0 ? thread.messages[index + 1] : undefined;
    if (!next || next.role !== "user") return null;
    return next.content
      .map((part) => (part.type === "text" ? part.text : ""))
      .join("")
      .trim();
  });
  const isLast = useAuiState(({ message }) => message.isLast);
  const { sent, reply } = useReply();
  const shown = parts.every((part) => askUserShown(part.result));
  const answerable =
    shown &&
    isLast &&
    !threadRunning &&
    !dictating &&
    answer === null &&
    sent === null;

  if (answer !== null || (shown && !isLast)) return <Answered questions={questions} answer={answer} />;
  return (
    <Card
      questions={questions}
      answerable={answerable}
      busy={!shown}
      onAnswer={(text) => {
        if (answerable) reply(text);
      }}
    />
  );
}

const MARK = "grid size-4 shrink-0 place-items-center rounded-[4px] border";

function Card({
  questions,
  answerable,
  busy,
  onAnswer,
}: {
  questions: readonly Asked[];
  answerable: boolean;
  busy: boolean;
  onAnswer: (text: string) => void;
}) {
  const t = useT();
  const messageId = useAuiState(({ message }) => message.id);
  const [given, setGiven] = useState<Record<string, Given>>(() => unsent.get(messageId) ?? {});
  const [at, setAt] = useState(0);
  const card = useRef<HTMLDivElement>(null);
  const several = questions.length > 1;
  const now = questions[at];
  const mine = (now && given[now.id]) || NOTHING;
  const isLast = at === questions.length - 1;
  const answered = mine.picked.length > 0 || mine.own.trim() !== "";

  // The keys answer at once, unless something else is being written or read.
  useEffect(() => {
    if (!answerable) return;
    const focused = document.activeElement;
    const resting =
      focused === document.body ||
      card.current?.contains(focused) ||
      (focused instanceof HTMLTextAreaElement && focused.matches(COMPOSER_INPUT_SELECTOR) && !focused.value);
    if (!resting) return;
    card.current?.querySelector<HTMLElement>("[data-choice]")?.focus({ preventScroll: true });
  }, [answerable, at]);

  if (!now) return null;

  const words = ({ id, options }: Asked, all: Record<string, Given>) => {
    const { picked, own, skipped } = all[id] ?? NOTHING;
    if (skipped) return t("askUser.skipMessage");
    return askUserJoined([...picked.map((index) => options[index]?.label ?? ""), own.trim()].filter(Boolean));
  };
  const keep = (next: Given) => {
    const all = { ...given, [now.id]: next };
    setGiven(all);
    unsent.set(messageId, all);
    return all;
  };
  const go = (all: Record<string, Given>) => {
    if (!isLast) return setAt(at + 1);
    unsent.delete(messageId);
    const answers = questions.map((one) => ({ question: one.question, answer: words(one, all) }));
    // Skipped as a whole, it reads as one Skip, which keeps the next answer from asking again.
    onAnswer(questions.every(({ id }) => all[id]?.skipped) ? t("askUser.skipMessage") : askUserReply(answers));
  };
  const pick = (index: number) => {
    if (!answerable) return;
    if (now.multiple) {
      const picked = mine.picked.includes(index)
        ? mine.picked.filter((other) => other !== index)
        : [...mine.picked, index].sort((a, b) => a - b);
      keep({ picked, own: mine.own });
      return;
    }
    const all = keep({ picked: [index], own: "" });
    // The last of several waits for Send, so that all of them can be looked over.
    if (!several || !isLast) go(all);
  };
  const onward = () => {
    if (answerable && answered) go(given);
  };

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (!answerable || event.nativeEvent.isComposing) return;
    const field = card.current?.querySelector<HTMLInputElement>("input[data-choice]");
    const writing = event.target === field;
    const command = event.ctrlKey || event.metaKey;
    if (event.key === "Enter" && (command || writing)) {
      event.preventDefault();
      event.stopPropagation();
      onward();
      return;
    }
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      const rows = [...(card.current?.querySelectorAll<HTMLElement>("[data-choice]") ?? [])];
      const row = rows.indexOf(document.activeElement as HTMLElement);
      const next = rows[row + (event.key === "ArrowDown" ? 1 : -1)];
      if (row < 0 || !next) return;
      event.preventDefault();
      next.focus();
      return;
    }
    if (writing || command || event.altKey || event.key.length !== 1 || event.key === " ") return;
    const number = Number(event.key);
    if (number >= 1 && number <= now.options.length) {
      event.preventDefault();
      pick(number - 1);
    } else field?.focus(); // The letter lands there: whoever writes has an answer of their own.
  };

  return (
    <div
      ref={card}
      role="group"
      aria-label={t("askUser.label")}
      onKeyDown={onKeyDown}
      className="my-2 w-full max-w-xl overflow-hidden rounded-lg border border-border bg-card text-sm text-card-foreground"
      data-slot="ask-user"
    >
      <div className="flex items-start gap-2.5 px-3 pt-2.5 pb-2">
        <HugeiconsIcon icon={MessageQuestionIcon} className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
        <div className="min-w-0 flex-1">
          <p dir="auto" className="whitespace-pre-line font-medium leading-snug">
            {now.question}
          </p>
          {now.multiple && <p className="mt-0.5 text-xs text-muted-foreground">{t("askUser.several")}</p>}
        </div>
        {busy && <Spinner className="mt-0.5 size-3.5 shrink-0" />}
        {several && (
          <span className="shrink-0 rounded-md border border-border px-1.5 text-xs leading-5 tabular-nums text-muted-foreground">
            {at + 1}/{questions.length}
          </span>
        )}
      </div>
      <div key={now.id} className="flex flex-col">
        {now.options.map(({ label, description }, index) => {
          const picked = mine.picked.includes(index);
          return (
            <button
              key={label}
              type="button"
              data-choice={true}
              data-chosen={picked || undefined}
              role={now.multiple ? "checkbox" : undefined}
              aria-checked={now.multiple ? picked : undefined}
              disabled={!answerable}
              onClick={() => pick(index)}
              className={cn(
                "flex w-full cursor-pointer items-start gap-2.5 border-t border-border/60 px-3 py-1.5 text-left transition-colors focus-visible:bg-accent/60 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-inset focus-visible:ring-ring disabled:cursor-default",
                answerable ? "hover:bg-accent/60" : !picked && "text-muted-foreground",
                picked && "bg-switched-on/10 focus-visible:bg-switched-on/15",
                picked && answerable && "hover:bg-switched-on/15",
              )}
            >
              {now.multiple && (
                <span
                  aria-hidden={true}
                  className={cn(
                    MARK,
                    "mt-0.5",
                    picked ? "border-switched-on-fill bg-switched-on-fill text-white" : "border-input",
                  )}
                >
                  {picked && <HugeiconsIcon icon={Tick02Icon} strokeWidth={2.5} className="size-3" />}
                </span>
              )}
              <span dir="auto" className="min-w-0 flex-1 break-words leading-snug">
                {label}
                {description && (
                  <span className="mt-0.5 block text-xs leading-snug text-muted-foreground">{description}</span>
                )}
              </span>
              {picked && !now.multiple ? (
                <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="mt-0.5 size-4 shrink-0 text-switched-on" />
              ) : (
                <kbd
                  aria-hidden={true}
                  className="w-4 shrink-0 text-center font-sans text-xs leading-5 tabular-nums text-muted-foreground"
                >
                  {index + 1}
                </kbd>
              )}
            </button>
          );
        })}
        {answerable && (
          <input
            type="text"
            data-choice={true}
            dir="auto"
            value={mine.own}
            maxLength={2000}
            placeholder={t("askUser.typeOwn")}
            aria-label={t("askUser.typeOwn")}
            onChange={({ target }) => keep({ picked: now.multiple ? mine.picked : [], own: target.value })}
            className="border-t border-border/60 bg-transparent px-3 py-1.5 leading-snug outline-none placeholder:text-muted-foreground focus:bg-accent/60"
          />
        )}
      </div>
      {answerable && (
        <div className="flex items-center gap-1.5 border-t border-border/60 px-2 py-1.5">
          {at > 0 && (
            <Button type="button" variant="ghost" size="sm" onClick={() => setAt(at - 1)}>
              {t("rewind.back")}
            </Button>
          )}
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="ms-auto text-muted-foreground"
            data-slot="ask-user-skip"
            onClick={() => go(keep({ ...NOTHING, skipped: true }))}
          >
            {t("askUser.skip")}
          </Button>
          {(several || now.multiple || mine.own.trim() !== "") && (
            <Button type="button" variant="dark" size="sm" disabled={!answered} onClick={onward}>
              {t(isLast ? "browser.annotate.send" : "tour.next")}
              <span aria-hidden={true} className="ms-1 font-sans text-ui-10p5 font-normal opacity-60 pointer-coarse:hidden">
                {keyCaps(modEnterLabel()).join(" ")}
              </span>
            </Button>
          )}
        </div>
      )}
    </div>
  );
}

/** Behind the user: a line like any other step. Opened, it shows what could have been picked. */
function Answered({ questions, answer }: { questions: readonly Asked[]; answer: string | null }) {
  const t = useT();
  const said = questions.length > 1 && answer !== null ? askUserAnswers(answer) : null;
  const [only] = questions;
  if (!only) return null;
  return (
    <ToolFallbackRoot data-chat-tool-call={only.id}>
      <ToolFallbackTrigger
        toolName="ask_user"
        icon={QuestionGlyph}
        title={
          questions.length > 1
            ? t("chatExtras.activity.ask.group", { count: questions.length })
            : t("chatExtras.activity.ask.done", { subject: only.question })
        }
      />
      <ToolFallbackContent>
        {questions.map(({ id, question, options, multiple }, index) => {
          const labels = options.map(({ label }) => label);
          const picked = askUserPicked(labels, questions.length > 1 ? (said?.[index]?.answer ?? null) : answer, multiple);
          return (
            <div key={id} className="flex flex-col gap-1">
              {questions.length > 1 && <p dir="auto" className="text-foreground">{question}</p>}
              {options.map(({ label, description }, option) => (
                <p key={label} dir="auto" className={cn("flex gap-2", picked.includes(option) && "text-foreground")}>
                  <span aria-hidden={true} className="grid size-4 shrink-0 place-items-center text-xs tabular-nums">
                    {picked.includes(option) ? (
                      <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} className="size-4 text-switched-on" />
                    ) : (
                      option + 1
                    )}
                  </span>
                  <span className="min-w-0 break-words">
                    {label}
                    {description && <span className="text-muted-foreground"> · {description}</span>}
                  </span>
                </p>
              ))}
            </div>
          );
        })}
      </ToolFallbackContent>
    </ToolFallbackRoot>
  );
}

const QuestionGlyph = (props: { className?: string }) => <HugeiconsIcon icon={MessageQuestionIcon} {...props} />;

export const AskUserToolUI = memo(
  AskUserToolUIImpl,
) as unknown as ToolCallMessagePartComponent;
AskUserToolUI.displayName = "AskUserToolUI";
