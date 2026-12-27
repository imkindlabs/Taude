// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { type ReactElement, useEffect, useRef, useState } from "react";
import type { BleepPlayer } from "@/assets/bleep";
import { mountHush } from "@/components/hush-player";
import { MascotImg } from "@/components/mascot-img";
import { prefersReducedMotion } from "@/features/settings/stores/appearance-custom-store";
import { cn } from "@/lib/utils";

/** The animation redraws every frame, so it plays for a moment and rests: a model may need the GPU. */
const PLAY_MS = 7000;

/** The mascot, moving. Shows its still until the player loads, when motion is reduced, or if it fails. */
export function BleepMascot({
  state = "idle",
  className,
  loop = false,
}: {
  state?: string;
  className?: string;
  /** Keeps moving while on screen, for short waits such as starting up. */
  loop?: boolean;
}): ReactElement {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas || prefersReducedMotion()) return;
    let player: Pick<BleepPlayer, "start" | "stop"> | null = null;
    let rest: ReturnType<typeof setTimeout> | undefined;
    let seen = true;
    let closed = false;

    const pause = () => {
      clearTimeout(rest);
      player?.stop();
    };
    const play = () => {
      if (!player || !seen || document.hidden) return;
      player.start();
      clearTimeout(rest);
      if (!loop) rest = setTimeout(pause, PLAY_MS);
    };
    const onVisibility = () => (document.hidden ? pause() : loop && play());
    const observer = new IntersectionObserver(([entry]) => {
      seen = entry?.isIntersecting ?? false;
      if (seen) play();
      else pause();
    });

    void import("@/assets/bleep.js")
      .then(() => {
        if (closed || !window.Bleep) return;
        player = state === "hush" ? mountHush(canvas) : window.Bleep.mount(canvas, { state, view: "tight" });
        if (!player) return;
        setReady(true);
        play();
        observer.observe(canvas);
      })
      .catch(() => undefined);
    document.addEventListener("visibilitychange", onVisibility);
    canvas.addEventListener("pointerenter", play);
    return () => {
      closed = true;
      pause();
      observer.disconnect();
      document.removeEventListener("visibilitychange", onVisibility);
      canvas.removeEventListener("pointerenter", play);
    };
  }, [state, loop]);

  // "hush" ends gagged, so until it plays he is shown as he starts.
  const still = state === "hush" && !prefersReducedMotion() ? "idle" : state;
  return (
    <span aria-hidden="true" className={cn("relative inline-block shrink-0", className)}>
      {!ready && <MascotImg src={`bleep/${still}.webp`} className="absolute inset-0 size-full object-contain" />}
      <canvas ref={canvasRef} className={cn("absolute inset-0 size-full", !ready && "opacity-0")} />
    </span>
  );
}
