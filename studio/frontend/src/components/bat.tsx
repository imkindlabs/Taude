// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type ReactElement, useEffect, useRef, useState } from "react";
import { type BatAct, STAGE, TALL, baseOf, blocks, lengthOf, palette, stillOf } from "@/assets/bat";
import { prefersReducedMotion } from "@/features/settings/stores/appearance-custom-store";
import { isLateNight } from "@/lib/late-night";
import { cn } from "@/lib/utils";

/** He moves for about this long and rests: a model may need the graphics card. */
const PLAY_SECONDS = 7;

/**
 * The mascot. The box is as tall as he stands and he stands on its lower edge; wings, jumps and the line he hangs
 * from reach out of it.
 * A click turns him to his other side.
 */
export function Bat({
  act = "idle",
  evil: chosen,
  loop = false,
  className,
}: {
  act?: BatAct;
  /** By the clock when left out: good by day, evil late at night. */
  evil?: boolean;
  /** Keeps moving while on screen, for short waits such as starting up. */
  loop?: boolean;
  className?: string;
}): ReactElement {
  const boxRef = useRef<HTMLSpanElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const turnTo = useRef<(evil: boolean) => void>(() => {});
  const [late] = useState(isLateNight);
  const evil = chosen ?? late;
  const wanted = useRef(evil);

  useEffect(() => {
    const box = boxRef.current;
    const canvas = canvasRef.current;
    const context = canvas?.getContext("2d");
    if (!box || !canvas || !context) return;
    const calm = prefersReducedMotion();
    // He wakes from his nap once, lands on his feet and stays up.
    let doing = act;
    let side = wanted.current;
    let flipping = false;
    let request = 0;
    let shown = 0;
    let last: number | null = null;
    let drawn = -1;
    let seen = true;

    const draw = (seconds: number) => {
      const scale = window.devicePixelRatio || 1;
      // Whole pixels for a block, or he would look smeared.
      const block = Math.max(1, Math.floor((Math.min(box.clientWidth, box.clientHeight) * scale) / TALL));
      const width = STAGE.width * block;
      if (canvas.width !== width) {
        canvas.width = width;
        canvas.height = STAGE.height * block;
      }
      canvas.style.width = `${width / scale}px`;
      canvas.style.bottom = `${(-(STAGE.floor + baseOf(doing)) * block) / scale}px`;
      const colours = palette(document.documentElement.classList.contains("dark"));
      context.clearRect(0, 0, canvas.width, canvas.height);
      for (const [x, y, w, h, colour] of blocks(flipping ? "flip" : doing, seconds, side)) {
        context.fillStyle = colours[colour];
        context.fillRect(x * block, y * block, w * block, h * block);
      }
    };
    const rest = () => draw(calm ? stillOf(doing) : 0);

    const pause = () => {
      cancelAnimationFrame(request);
      request = 0;
      last = null;
    };
    const step = (now: number) => {
      // A long gap is a hidden window or a busy one, not a part of the act.
      if (last !== null) shown += Math.min(now - last, 100) / 1000;
      last = now;
      if (flipping && shown >= lengthOf("flip")) {
        side = !side;
        flipping = side !== wanted.current;
        shown = 0;
      }
      const length = lengthOf(doing);
      // He stops where an act begins again, so nothing jumps.
      if (!flipping && !loop && shown >= Math.ceil(PLAY_SECONDS / length) * length) {
        pause();
        shown = 0;
        if (doing === "nap") doing = "idle";
        rest();
        return;
      }
      const at = Math.floor(shown * STAGE.fps);
      if (at !== drawn) draw(shown);
      drawn = at;
      request = requestAnimationFrame(step);
    };
    const play = () => {
      if (calm || request !== 0 || !seen || document.hidden) return;
      request = requestAnimationFrame(step);
    };
    turnTo.current = (evilNow) => {
      wanted.current = evilNow;
      if (flipping || side === evilNow) return;
      if (calm) {
        side = evilNow;
        rest();
        return;
      }
      flipping = true;
      shown = 0;
      play();
    };
    const turn = () => turnTo.current(!wanted.current);
    const onVisibility = () => (document.hidden ? pause() : play());

    rest();
    const onScreen = new IntersectionObserver(([entry]) => {
      seen = entry?.isIntersecting ?? false;
      if (seen) play();
      else pause();
    });
    onScreen.observe(box);
    // While he rests nothing else would draw him in new colours or in a new size.
    const redraw = () => request === 0 && rest();
    const resized = new ResizeObserver(redraw);
    resized.observe(box);
    const recoloured = new MutationObserver(redraw);
    recoloured.observe(document.documentElement, { attributeFilter: ["class"] });
    document.addEventListener("visibilitychange", onVisibility);
    box.addEventListener("pointerenter", play);
    box.addEventListener("click", turn);
    return () => {
      pause();
      onScreen.disconnect();
      resized.disconnect();
      recoloured.disconnect();
      document.removeEventListener("visibilitychange", onVisibility);
      box.removeEventListener("pointerenter", play);
      box.removeEventListener("click", turn);
    };
  }, [act, loop]);

  // Told to change sides he turns around, he is never swapped.
  useEffect(() => turnTo.current(evil), [evil]);

  return (
    <span ref={boxRef} aria-hidden="true" className={cn("relative inline-block shrink-0", className)}>
      <canvas ref={canvasRef} className="pointer-events-none absolute left-1/2 max-w-none -translate-x-1/2 [image-rendering:pixelated]" />
    </span>
  );
}
