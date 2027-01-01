// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import {
  type KeyboardEvent,
  type PointerEvent,
  type ReactElement,
  type ReactNode,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import type { SliderLevel } from "@/components/assistant-ui/composer-model-picker/picker-model";
import { useAppearanceCustomStore } from "@/features/settings";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";
import { type EffortStream, startEffortStream } from "./effort-stream";
import { barPosition, nearestStop, stopAfterKey } from "./effort-stops";

const KNOB = 24;

/** The Faster/Smarter bar: a boxy track, one stop per level, and a red stream behind the highest one. */
export function EffortBar({
  levels,
  value,
  onChange,
  title,
  usual,
  help,
}: {
  levels: readonly SliderLevel[];
  value: string;
  onChange: (value: string) => void;
  title: string;
  /** The level the model itself starts at, marked on the bar. */
  usual?: string | null;
  help?: ReactNode;
}): ReactElement {
  const t = useT();
  const trackRef = useRef<HTMLDivElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const streamRef = useRef<EffortStream | null>(null);
  const [width, setWidth] = useState(0);
  /** Where the pointer holds the knob, as its left edge; null when it rests on a stop. */
  const [held, setHeld] = useState<number | null>(null);

  useLayoutEffect(() => {
    const track = trackRef.current;
    if (!track) return;
    setWidth(track.clientWidth);
    const observer = new ResizeObserver(() => setWidth(track.clientWidth));
    observer.observe(track);
    return () => observer.disconnect();
  }, []);

  const count = levels.length;
  const selected = Math.max(0, levels.findIndex((level) => level.value === value));
  const span = Math.max(0, width - KNOB);
  const index = held === null ? selected : nearestStop(held, span, count);
  const left = held ?? barPosition(index, span, count);
  // Two stops are a plain on and off, with no highest level to celebrate.
  const top = count > 2 && index === count - 1;
  const usualIndex = usual ? levels.findIndex((level) => level.value === usual) : -1;

  useEffect(() => {
    if (!canvasRef.current) return;
    const still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    const stream = startEffortStream(canvasRef.current, still);
    streamRef.current = stream;
    return () => {
      streamRef.current = null;
      stream.stop();
    };
  }, []);
  const round = useAppearanceCustomStore((s) => s.customization.corners === "round");
  useEffect(() => {
    // From under the middle of a round knob.
    if (width > 0) streamRef.current?.set({ edge: round ? left + KNOB / 2 : left - 1, on: top });
  }, [left, top, width, round]);

  const commit = (next: number) => {
    const level = levels[next];
    if (level && level.value !== value) onChange(level.value);
  };
  const follow = (event: PointerEvent<HTMLDivElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    // The window can be zoomed, and the pointer is not.
    const zoom = box.width > 0 ? width / box.width : 1;
    const at = (event.clientX - box.left) * zoom - KNOB / 2;
    setHeld(Math.min(span, Math.max(0, at)));
  };
  const letGo = () => {
    if (held !== null) commit(nearestStop(held, span, count));
    setHeld(null);
  };
  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    const next = stopAfterKey(event.key, selected, count);
    if (next === null) return;
    event.preventDefault();
    event.stopPropagation();
    commit(next);
  };

  return (
    <div className="flex w-full flex-col" data-effort-top={top || undefined}>
      <div className="flex items-center gap-1.5 text-ui-14">
        <span className="text-muted-foreground">{title}</span>
        <span key={levels[index]?.value} className="effort-bar-word font-medium">
          {levels[index]?.label}
        </span>
        {help ? <span className="ms-auto flex">{help}</span> : null}
      </div>
      <div className="mt-3 flex justify-between text-ui-12p5 text-muted-foreground">
        <span>{t("chatComposer.effort.faster")}</span>
        <span>{t("chatComposer.effort.smarter")}</span>
      </div>
      <div
        ref={trackRef}
        role="slider"
        tabIndex={0}
        aria-label={title}
        aria-valuemin={0}
        aria-valuemax={Math.max(0, count - 1)}
        aria-valuenow={index}
        aria-valuetext={levels[index]?.label}
        data-held={held !== null || undefined}
        className="effort-bar mt-1.5"
        onPointerDown={(event) => {
          if (event.button !== 0) return;
          event.currentTarget.setPointerCapture(event.pointerId);
          follow(event);
        }}
        onPointerMove={(event) => {
          if (held !== null) follow(event);
        }}
        onPointerUp={letGo}
        onPointerCancel={() => setHeld(null)}
        onKeyDown={onKeyDown}
      >
        <div className="effort-bar-fill" style={{ width: left + KNOB / 2 }} />
        <canvas ref={canvasRef} className="effort-bar-stream" aria-hidden="true" />
        {width > 0
          ? levels.map((level, i) => (
              <span
                key={level.value}
                className={cn("effort-bar-stop", i === usualIndex && "effort-bar-usual")}
                data-under={i === index || undefined}
                style={{ left: barPosition(i, span, count) + KNOB / 2 }}
              />
            ))
          : null}
        <div className="effort-bar-knob" style={{ transform: `translateX(${left}px)` }} />
      </div>
      {usualIndex >= 0 && width > 0 ? (
        <div className="relative mt-1 h-4 text-ui-11p5 text-muted-foreground">
          <span
            className={cn(
              "absolute whitespace-nowrap",
              usualIndex === 0 ? "start-0" : usualIndex === count - 1 ? "end-0" : "-translate-x-1/2",
            )}
            style={
              usualIndex === 0 || usualIndex === count - 1
                ? undefined
                : { left: barPosition(usualIndex, span, count) + KNOB / 2 }
            }
          >
            {t("chatComposer.effort.recommended")}
          </span>
        </div>
      ) : null}
    </div>
  );
}
