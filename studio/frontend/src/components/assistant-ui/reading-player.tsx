// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** What is being read aloud, with everything to do about it: hold, move, speed, automatic reading, close. */

import "@/i18n/en/surfaces";
import "./reading-player.css";
import { Cancel01Icon, Tick02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FC, type KeyboardEvent, type PointerEvent, useEffect, useRef, useState, useSyncExternalStore } from "react";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { stopActiveSpeech } from "@/features/chat/voice/active-speech";
import { readingMark } from "@/features/chat/voice/reading-mark";
import type { ReadingSession, ReadingView } from "@/features/chat/voice/reading-session";
import { barsOf, clock, lengthOf } from "@/features/chat/voice/reading-wave";
import { useSettingsDialogStore, useVoiceSettingsStore } from "@/features/settings";
import { useT } from "@/i18n";
import { PauseIcon } from "@/lib/media-control-icons";
import { PlayIcon } from "@/lib/play-icon";
import { setReadsAloud } from "./read-aloud-switch";
import { TooltipIconButton } from "./tooltip-icon-button";

const SPEEDS = [0.75, 1, 1.25, 1.5, 2];
const STEP_SECONDS = 5;

export const ReadingPlayer: FC<{
  session: ReadingSession;
  /** The message that is read, where it is on the page. */
  messageId?: string;
}> = ({ session, messageId }) => {
  const t = useT();
  const view = useSyncExternalStore(session.subscribe, session.view);
  const always = useVoiceSettingsStore((state) => state.autoReadAloud);
  const held = view.phase === "paused";
  const toggle = () => (held ? session.resume() : session.pause());
  useMediaKeys(session, view);
  useMark(session, messageId);

  return (
    <div className="reading-player" role="group" aria-label={t("messageActions.readAloud")} data-phase={view.phase}>
      <TooltipIconButton
        tooltip={t(held ? "messageActions.resumeReading" : "messageActions.pauseReading")}
        side="top"
        className="reading-player-button"
        onClick={toggle}
      >
        {held ? <PlayIcon className="fill-current" strokeWidth={1.5} /> : <HugeiconsIcon icon={PauseIcon} className="reading-player-pause" />}
      </TooltipIconButton>
      <Wave session={session} view={view} label={t("messageActions.readingPosition")} />
      <DropdownMenu>
        <DropdownMenuTrigger asChild={true}>
          <button type="button" className="reading-player-text" aria-label={`${t("messageActions.readingSpeed")}: ${view.rate}×`}>
            {view.rate}×
          </button>
        </DropdownMenuTrigger>
        <DropdownMenuContent side="top" align="end" sideOffset={8} className="reading-player-speeds">
          {SPEEDS.map((speed) => (
            <DropdownMenuItem
              key={speed}
              onSelect={() => {
                session.setRate(speed);
                useVoiceSettingsStore.getState().setTtsRate(speed);
              }}
            >
              <span className="flex-1 tabular-nums">{speed}×</span>
              {speed === view.rate && <HugeiconsIcon icon={Tick02Icon} strokeWidth={2} />}
            </DropdownMenuItem>
          ))}
          <DropdownMenuSeparator />
          <DropdownMenuItem onSelect={() => useSettingsDialogStore.getState().openDialog("voice")}>
            {t("messageActions.changeVoice")}
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
      <button
        type="button"
        className="reading-player-text"
        aria-pressed={always}
        title={t(always ? "messageActions.autoReadTurnOff" : "messageActions.autoReadTurnOn")}
        onClick={() => {
          setReadsAloud(!always, t);
          if (always) stopActiveSpeech();
        }}
      >
        {t("messageActions.autoRead")}
      </button>
      <TooltipIconButton tooltip={t("messageActions.stopReading")} side="top" className="reading-player-button" onClick={stopActiveSpeech}>
        <HugeiconsIcon icon={Cancel01Icon} strokeWidth={1.75} />
      </TooltipIconButton>
    </div>
  );
};

export default ReadingPlayer;

const Wave: FC<{ session: ReadingSession; view: ReadingView; label: string }> = ({ session, view, label }) => {
  const canvas = useRef<HTMLCanvasElement | null>(null);
  const time = useRef<HTMLSpanElement | null>(null);
  const [aim, setAim] = useState<number | null>(null);
  const total = lengthOf(view);

  useEffect(() => {
    const line = canvas.current;
    if (!line) return;
    let frame = 0;
    const draw = () => {
      const at = aim ?? session.at();
      drawWave(line, view, at / total);
      const words = view.writing ? clock(at) : `${clock(at)} / ${clock(total)}`;
      if (time.current && time.current.textContent !== words) time.current.textContent = words;
      line.setAttribute("aria-valuenow", String(Math.floor(at)));
      line.setAttribute("aria-valuetext", words);
      if (view.phase === "playing" && aim === null) frame = requestAnimationFrame(draw);
    };
    draw();
    const resized = new ResizeObserver(draw);
    resized.observe(line);
    return () => {
      cancelAnimationFrame(frame);
      resized.disconnect();
    };
  }, [session, view, total, aim]);

  const secondsAt = (event: PointerEvent<HTMLCanvasElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    return Math.min(1, Math.max(0, (event.clientX - box.left) / Math.max(1, box.width))) * total;
  };
  const move = (event: KeyboardEvent) => {
    const to = { ArrowLeft: -STEP_SECONDS, ArrowDown: -STEP_SECONDS, ArrowRight: STEP_SECONDS, ArrowUp: STEP_SECONDS, Home: -total }[event.key];
    if (to === undefined) return;
    event.preventDefault();
    session.seek(session.at() + to);
  };

  return (
    <div className="reading-player-line" dir="ltr">
      <canvas
        ref={canvas}
        className="reading-player-wave"
        role="slider"
        tabIndex={0}
        aria-label={label}
        aria-valuemin={0}
        aria-valuemax={Math.ceil(total)}
        onKeyDown={move}
        onPointerDown={(event) => {
          event.currentTarget.setPointerCapture(event.pointerId);
          setAim(secondsAt(event));
        }}
        onPointerMove={(event) => aim !== null && setAim(secondsAt(event))}
        onPointerUp={(event) => {
          if (aim === null) return;
          session.seek(secondsAt(event));
          setAim(null);
        }}
        onPointerCancel={() => setAim(null)}
      />
      <span ref={time} className="reading-player-time" />
    </div>
  );
};

/** Bars of two pixels with two between them, in the colour of the text. */
function drawWave(canvas: HTMLCanvasElement, view: ReadingView, share: number): void {
  const pen = canvas.getContext("2d");
  const { clientWidth: width, clientHeight: height } = canvas;
  if (!pen || width === 0) return;
  const dense = window.devicePixelRatio || 1;
  if (canvas.width !== Math.round(width * dense) || canvas.height !== Math.round(height * dense)) {
    canvas.width = Math.round(width * dense);
    canvas.height = Math.round(height * dense);
  }
  pen.setTransform(dense, 0, 0, dense, 0, 0);
  pen.clearRect(0, 0, width, height);
  pen.fillStyle = getComputedStyle(canvas).color;
  const bars = barsOf(view, Math.floor(width / 4));
  bars.forEach((loud, i) => {
    const tall = Math.max(2, Math.round(loud * height));
    // The bar it is in fills as it goes.
    const said = Math.min(1, Math.max(0, share * bars.length - i));
    pen.globalAlpha = 0.26 + said * 0.6;
    pen.beginPath();
    pen.roundRect(i * 4 + 1, (height - tall) / 2, 2, tall, 1);
    pen.fill();
  });
}

/** Headphone buttons, the keyboard's media keys and the system's own player. */
function useMediaKeys(session: ReadingSession, view: ReadingView): void {
  const t = useT();
  const held = view.phase === "paused";
  useEffect(() => {
    const media = navigator.mediaSession;
    if (!media) return;
    const title = t("messageActions.readAloud");
    media.metadata = new MediaMetadata({ title });
    const does: Partial<Record<MediaSessionAction, () => void>> = {
      play: () => session.resume(),
      pause: () => session.pause(),
      stop: stopActiveSpeech,
      seekbackward: () => session.seek(session.at() - STEP_SECONDS),
      seekforward: () => session.seek(session.at() + STEP_SECONDS),
    };
    const all = Object.entries(does) as [MediaSessionAction, () => void][];
    for (const [action, act] of all) media.setActionHandler(action, act);
    return () => {
      for (const [action] of all) media.setActionHandler(action, null);
      media.metadata = null;
      media.playbackState = "none";
    };
  }, [session, t]);
  useEffect(() => {
    if (navigator.mediaSession) navigator.mediaSession.playbackState = held ? "paused" : "playing";
  }, [held]);
}

function useMark(session: ReadingSession, messageId: string | undefined): void {
  useEffect(() => {
    if (!messageId) return;
    const mark = readingMark();
    const look = () => mark.show(messageId, session.sentence());
    look();
    const timer = setInterval(look, 200);
    return () => {
      clearInterval(timer);
      mark.clear();
    };
  }, [session, messageId]);
}
