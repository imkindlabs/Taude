// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { Spinner } from "@/components/ui/spinner";
import { subscribeDictationLevel } from "@/features/chat";
import { dictationStarting } from "@/features/chat/adapters/dictation-progress";
import type { StudioDictationSession } from "@/features/chat/adapters/studio-web-speech-dictation-adapter";
import { dictationKey } from "@/features/chat/utils/dictation-send";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { COMPOSER_SURFACE } from "@/lib/surface-registry";
import { useAui, useAuiState } from "@assistant-ui/react";
import { ArrowUpIcon } from "lucide-react";
import { type FC, useEffect, useRef, useState } from "react";
import { SendKeys } from "./send-keys";
import { TooltipIconButton } from "./tooltip-icon-button";
import { useDictationProgress } from "./use-dictation-progress";
import { Button } from "@/components/ui/button";
import { StopIcon } from "@/lib/media-control-icons";
import { cn } from "@/lib/utils";
import { Cancel01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";

const BAR_COUNT = 48;
// The peak stays inside the 40px pill.
const MIN_HEIGHT = 4;
const MAX_HEIGHT = 26;
const PUSH_INTERVAL_MS = 120;
// No mic level for this long (e.g. no Web Audio): fall back to an idle shimmer.
const IDLE_AFTER_MS = 450;
const WAVE_BAR_IDS = Array.from(
  { length: BAR_COUNT },
  (_, index) => `wave-bar-${index}`,
);

function barHeight(level: number): string {
  const px = MIN_HEIGHT + level * (MAX_HEIGHT - MIN_HEIGHT);
  return `calc(${px.toFixed(2)}px * var(--ui-space-scale, 1))`;
}

function formatElapsed(ms: number): string {
  const total = Math.floor(ms / 1000);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s.toString().padStart(2, "0")}`;
}

// Not --secondary: brand green on light, too close to --card on dark.
const BAR_BUTTON =
  "size-7 rounded-[7px] bg-accent text-foreground hover:bg-accent/70 dark:bg-[rgb(255_255_255_/_calc(0.1*var(--contrast-wash-gain,1)))] dark:hover:bg-[rgb(255_255_255_/_calc(0.16*var(--contrast-wash-gain,1)))]";

export const ChatDictationBar: FC<{
  // Not local state: the bar remounts when the user returns to the chat.
  session?: StudioDictationSession;
  chatActive: boolean;
  onSend?: () => void;
  onDiscard?: () => void;
  sendDisabled?: boolean;
}> = ({ session, chatActive, onSend, onDiscard, sendDisabled }) => {
  const t = useT();
  const aui = useAui();
  const isDictating = useAuiState((s) => s.composer.dictation != null);
  const progress = useDictationProgress(session);
  const { phase, startedAt, stoppedAt } = progress;
  const starting = dictationStarting(progress);
  const [sending, setSending] = useState(false);
  const [now, setNow] = useState(() => Date.now());
  const elapsed =
    startedAt === null ? 0 : Math.max(0, (stoppedAt ?? now) - startedAt);
  const recordingRef = useRef(true);
  recordingRef.current = phase === "recording" && !starting;
  // Extra slot: newest sample lands here; the last visible bar slides toward it.
  const barsRef = useRef<number[]>(new Array(BAR_COUNT + 1).fill(0));
  const rowRef = useRef<HTMLDivElement | null>(null);
  const barRef = useRef<HTMLFieldSetElement | null>(null);

  useEffect(() => {
    if (!isDictating) {
      return;
    }

    let peak = 0;
    let smoothed = 0;
    let lastLevelAt = 0;
    const barEls = rowRef.current
      ? Array.from(rowRef.current.children).filter(
          (el): el is HTMLElement => el instanceof HTMLElement,
        )
      : [];
    // Painted imperatively so React never overwrites these heights on a timer re-render.
    for (const el of barEls) {
      el.style.height = barHeight(0);
      el.style.opacity = "0.45";
    }

    const commitSample = () => {
      const bars = barsRef.current;
      let level = peak;
      peak = 0;
      if (Date.now() - lastLevelAt > IDLE_AFTER_MS) {
        level = 0.075 + 0.055 * (1 + Math.sin(Date.now() / 360));
      }
      const visual = Math.min(1, Math.max(0, level) ** 0.62 * 1.45);
      smoothed =
        visual >= smoothed
          ? smoothed * 0.2 + visual * 0.8
          : smoothed * 0.78 + visual * 0.22;
      bars.push(smoothed);
      while (bars.length > BAR_COUNT + 1) {
        bars.shift();
      }
    };

    // Keep the loudest level between advances so downsampling does not swallow peaks.
    const unsub = subscribeDictationLevel((level) => {
      if (level > peak) {
        peak = level;
      }
      lastLevelAt = Date.now();
    });

    let lastPushAt = performance.now();
    let shownQuarter = -1;
    let raf = 0;

    const frame = () => {
      raf = requestAnimationFrame(frame);
      if (!recordingRef.current) {
        return;
      }

      const now = performance.now();
      const bars = barsRef.current;
      let steps = 0;
      while (now - lastPushAt >= PUSH_INTERVAL_MS && steps < BAR_COUNT + 1) {
        commitSample();
        lastPushAt += PUSH_INTERVAL_MS;
        steps++;
      }
      // Drop stale backlog if rAF was paused (tab backgrounded).
      if (now - lastPushAt >= PUSH_INTERVAL_MS) {
        lastPushAt = now;
      }

      const phase = Math.min(1, (now - lastPushAt) / PUSH_INTERVAL_MS);
      for (let i = 0; i < barEls.length; i++) {
        const a = bars[i] ?? 0;
        const b = bars[i + 1] ?? a;
        const v = a + (b - a) * phase;
        // Height, not scaleY, so the rounded caps stay round at every level.
        barEls[i].style.height = barHeight(v);
        barEls[i].style.opacity = `${0.45 + v * 0.55}`;
      }

      const tick = Date.now();
      const quarter = Math.floor(tick / 250);
      if (quarter !== shownQuarter) {
        shownQuarter = quarter;
        setNow(tick);
      }
    };
    raf = requestAnimationFrame(frame);

    // Reset in cleanup, not with a synchronous setState in the effect body.
    return () => {
      unsub();
      cancelAnimationFrame(raf);
      setSending(false);
      barsRef.current = new Array(BAR_COUNT + 1).fill(0);
    };
  }, [isDictating]);

  const stop = () => aui.composer().stopDictation();
  const send = () => {
    if (sendDisabled) return;
    if (!onSend) {
      stop();
      return;
    }
    setSending(true);
    onSend();
  };
  const discard = onDiscard ?? (() => session?.cancel());
  const keysRef = useRef({ stop, send, discard, phase });
  useEffect(() => {
    keysRef.current = { stop, send, discard, phase };
  });

  useEffect(() => {
    if (!isDictating || !chatActive) {
      return;
    }
    const onEscape = (event: KeyboardEvent) => {
      // defaultPrevented: an open dialog or menu already claimed this Escape.
      if (event.key !== "Escape" || event.defaultPrevented) {
        return;
      }
      keysRef.current.discard();
    };
    // Before the message box, where Enter sends, Shift+Enter starts a new line and Escape stops a response.
    const onBoxKey = (event: KeyboardEvent) => {
      const target = event.target instanceof Element ? event.target : null;
      const box = target?.closest(COMPOSER_SURFACE);
      if (!box && target !== document.body) return;
      if (box && !barRef.current?.parentElement?.contains(box)) return;
      // Its open list of skills takes the key.
      if (box?.getAttribute("aria-expanded") === "true") return;
      if (box && event.key === "Escape" && !event.isComposing) {
        event.preventDefault();
        event.stopPropagation();
        keysRef.current.discard();
        return;
      }
      const action = dictationKey(event, keysRef.current.phase);
      if (!action) return;
      event.preventDefault();
      event.stopPropagation();
      if (action !== "ignore") keysRef.current[action]();
    };
    window.addEventListener("keydown", onEscape);
    window.addEventListener("keydown", onBoxKey, true);
    return () => {
      window.removeEventListener("keydown", onEscape);
      window.removeEventListener("keydown", onBoxKey, true);
    };
  }, [isDictating, chatActive]);

  if (!isDictating) {
    return null;
  }

  const failed = phase === "failed";
  const transcribing = phase === "transcribing";
  const discardLabel = transcribing
    ? t("chatComposer.cancelTranscription")
    : t("chatComposer.discardRecording");

  return (
    <fieldset
      ref={barRef}
      className="unsloth-dictation-bar order-2 m-0 flex min-w-0 flex-1 items-center gap-0 border-0 p-0"
      style={failed ? { minWidth: 0 } : undefined}
      aria-label={t("settings.voice.dictation.sectionTitle")}
    >
      <output aria-live="polite" className="sr-only">
        {transcribing ? t("settings.voice.dictation.audioUploadTranscribing") : ""}
      </output>
      <TooltipIconButton
        type="button"
        tooltip={discardLabel}
        aria-label={discardLabel}
        variant="ghost"
        onClick={discard}
        className={cn("unsloth-dictation-discard shrink-0", BAR_BUTTON)}
      >
        <HugeiconsIcon icon={Cancel01Icon} strokeWidth={1.75} className="size-icon" />
      </TooltipIconButton>
      <div
        ref={rowRef}
        aria-hidden="true"
        className={cn(
          "unsloth-dictation-wave grid h-[calc(32px*var(--ui-space-scale,1))] min-w-0 flex-1 items-center overflow-hidden px-3 [mask-image:linear-gradient(to_right,transparent,#000_8%,#000_92%,transparent)]",
          failed && "hidden",
        )}
        style={{
          gridTemplateColumns: `repeat(${BAR_COUNT}, minmax(2px, 3px))`,
          justifyContent: "space-between",
        }}
      >
        {WAVE_BAR_IDS.map((barId) => (
          <span
            key={barId}
            className="h-1 w-full rounded-full bg-foreground opacity-45"
          />
        ))}
      </div>
      {failed ? (
        <p
          role="alert"
          className="min-w-0 flex-1 truncate pl-3 pr-2 text-sm text-muted-foreground"
        >
          {t("settings.voice.dictation.audioUploadFailed")}
        </p>
      ) : (
        <span className="unsloth-dictation-timer mr-4 flex shrink-0 items-center gap-1.5 tabular-nums text-sm text-muted-foreground">
          <span
            aria-hidden="true"
            className={
              phase === "recording" && !starting
                ? "size-1.5 animate-pulse rounded-full bg-destructive"
                : "size-1.5 rounded-full bg-muted-foreground/50"
            }
          />
          {starting ? t("chatExtras.startFile.starting") : formatElapsed(elapsed)}
        </span>
      )}
      <div
        className={cn(
          "unsloth-dictation-actions flex items-center gap-1",
          failed ? "min-w-0" : "shrink-0",
        )}
      >
        {failed ? (
          <Button
            type="button"
            size="sm"
            data-retry=""
            className="h-7 min-w-0 shrink rounded-[7px] px-3"
            onClick={() => session?.retry?.()}
          >
            <span className="truncate">
              {t("settings.voice.dictation.audioUploadRetry")}
            </span>
          </Button>
        ) : (
          <>
            <TooltipIconButton
              type="button"
              tooltip={t("chatComposer.stopDictation")}
              tooltipContent={<SendKeys ways={[{ label: t("chatComposer.stopDictation"), keys: "Enter" }]} />}
              aria-label={t("chatComposer.stopDictation")}
              variant="ghost"
              onClick={stop}
              disabled={transcribing}
              className={BAR_BUTTON}
            >
              {transcribing && !sending ? (
                <Spinner className="size-3.5" />
              ) : (
                <HugeiconsIcon icon={StopIcon} className="composer-glyph-snap size-3.5 fill-current" />
              )}
            </TooltipIconButton>
            <TooltipIconButton
              type="button"
              tooltip={t("promptQueue.sendLabel")}
              tooltipContent={<SendKeys ways={[{ label: t("promptQueue.sendLabel"), keys: "Shift+Enter" }]} />}
              aria-label={t("promptQueue.sendLabel")}
              variant="default"
              onClick={send}
              disabled={transcribing || sendDisabled}
              className="aui-composer-send size-7 rounded-[7px]"
            >
              {transcribing && sending ? (
                <Spinner className="size-[calc(16px*var(--ui-space-scale,1))]" />
              ) : (
                <ArrowUpIcon className="unsloth-send-icon aui-composer-send-icon size-[calc(18px*var(--ui-space-scale,1))] stroke-2" />
              )}
            </TooltipIconButton>
          </>
        )}
      </div>
    </fieldset>
  );
};
