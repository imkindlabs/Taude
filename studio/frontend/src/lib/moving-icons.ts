// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { prefersReducedMotion } from "@/features/settings/stores/appearance-custom-store";

/** What a part does while it is `out` of place: 1 is all the way, 0 at rest, and a little below 0 as it springs past. */
type Move = (out: number) => string;
type Part = { move: Move; at?: string; after?: number };

const slide = (x: number, y = 0, after = 0): Part => ({ move: (v) => `translate(${x * v}px, ${y * v}px)`, after });
const turn = (degrees: number, at = "12px 12px", after = 0): Part => ({ move: (v) => `rotate(${degrees * v}deg)`, at, after });
const grow = (x: number, y: number, at: string, after = 0): Part => ({
  move: (v) => `scale(${1 - x * v}, ${1 - y * v})`,
  at,
  after,
});
const all = (count: number, part: Part): Part[] => Array.from({ length: count }, () => part);

/** The signs whose parts move on their own, found by how one of their lines begins; the parts in the order they are drawn. */
const SIGNS: [starts: string, parts: (Part | null)[]][] = [
  // The pen is lifted off the paper and set down again.
  ["M16.4249 4.", [{ move: (v) => `translate(${2.2 * v}px, ${-2.6 * v}px) rotate(${10 * v}deg)`, at: "14px 10px" }]],
  ["M3.78181 16", all(2, { move: (v) => `translate(${1.8 * v}px, ${-1.8 * v}px) rotate(${-12 * v}deg)`, at: "4px 20px" })],
  // The glass looks round.
  ["M17 17L21 2", all(2, turn(-24, "20px 20px"))],
  // The two arrows stand wide apart and close in.
  ["M16 6.99998", [slide(2.8), slide(-2.8)]],
  // The bubble pops out of its tail, and then it is written in.
  ["M21.9598 12", [grow(0.16, 0.16, "3.5px 20.5px"), grow(0.75, 0, "8.75px 12px", 0.05)]],
  ["M12 21.5C17", [grow(0.16, 0.16, "3.5px 20.5px"), slide(0, -2.6, 0.05)]],
  ["M20.9741 10", [grow(0.12, 0.12, "3px 18px"), slide(2.4, 2.4, 0.05)]],
  ["M21.4961 12", [grow(0.16, 0.16, "3.5px 20.5px"), turn(-90, "12px 12px", 0.04)]],
  // Four pieces come together.
  ["M21 6.75C21", [slide(2, -2), slide(-2, -2, 0.04), slide(2, 2, 0.08), slide(-2, 2, 0.12)]],
  ["M13.6903 19", [slide(2, 2), slide(2, -2, 0.04), slide(-2, 2, 0.08), slide(-2, -2, 0.12)]],
  // Folders lean open.
  ["M13.6656 6.", [{ move: (v) => `skewX(${-11 * v}deg) scaleY(${1 - 0.14 * v})`, at: "12px 20.5px" }]],
  ["M11 4L16 4C", [{ move: (v) => `skewX(${-11 * v}deg) scaleY(${1 - 0.14 * v})`, at: "12px 20.5px" }]],
  ["M2 19V8.991", [null, { move: (v) => `skewX(${-14 * v}deg) scaleY(${1 - 0.3 * v})`, at: "12px 20.5px" }]],
  ["M19 15V21M2", [null, turn(-90, "19px 18px")]],
  // Books are put on the shelf; the last one leans against them.
  ["M7.5 17.5V6", [slide(0, -4), slide(0, -4, 0.05), turn(-20, "20px 20px", 0.1)]],
  // The hills grow, then the sun comes up.
  ["M5 21C9.372", [slide(0, 4.5, 0.06), null, grow(0, 0.55, "12px 21.5px")]],
  ["M3 16L7.469", [grow(0, 0.55, "12px 17px"), slide(0, 4, 0.06), null]],
  ["M3.95631 10", [turn(-75, "12.06px 12px"), null]],
  ["M12 4V20M20", [turn(-90)]],
  ["M18.9991 19", all(2, turn(-90))],
  // Wound back, they spring to the hour.
  ["M12 8V12L14", [null, turn(-130)]],
  ["M12 7V17", [grow(0, 0.6, "12px 12px"), grow(0, 0.5, "16px 13px", 0.04), grow(0, -1.1, "20px 13px", 0.08), grow(0, 0.6, "8px 12px", 0.03), grow(0, -0.9, "4px 12px", 0.07)]],
  // The clapper falls shut.
  ["M3.49827 10", [null, turn(-15, "3.2px 10.5px"), turn(-15, "3.2px 10.5px"), turn(-15, "3.2px 10.5px"), grow(0.7, 0, "8px 18px", 0.06)]],
  ["M2 12H22", [null, grow(0.95, 0, "12px 12px"), null]],
  // Lines are written one after the other.
  ["M4 5L20 5", [grow(0.6, 0, "4px 5px"), grow(0.6, 0, "4px 12px", 0.05), grow(0.6, 0, "4px 19px", 0.1)]],
  ["M2 11.4C2 1", [grow(0.5, 0, "2px 12px", 0.05), grow(0.5, 0, "2px 4px"), grow(0.5, 0, "2px 20px", 0.1)]],
  ["M9.12109 5H", [grow(0.6, 0, "9px 5px"), grow(0.6, 0, "9px 12px", 0.05), grow(0.6, 0, "9px 19px", 0.1), slide(-2.5), slide(-2.5, 0, 0.05), slide(-2.5, 0, 0.1)]],
  ["M11 6L21 6", [grow(0.6, 0, "11px 6px"), grow(0.6, 0, "11px 12px", 0.05), grow(0.6, 0, "11px 18px", 0.1), grow(0.5, 0.5, "5px 7px", 0.03), grow(0.5, 0.5, "5px 18px", 0.1)]],
  ["M3 7H6", [null, null, null, null, slide(5), slide(-5, 0, 0.04)]],
  // The side opens.
  ["M9 3V21", [null, slide(-4.5)]],
  ["M15 3V21", [null, slide(4.5)]],
  ["M16 8L16 16", [null, slide(3)]],
  // Arrows come from where they point away.
  ["m12 19-7-7 ", [slide(4), grow(0.4, 0, "19px 12px")]],
  ["m12 5 7 7-7", [grow(0.4, 0, "5px 12px"), slide(-4)]],
  ["m5 12 7-7 7", [slide(0, 4), grow(0, 0.4, "12px 19px")]],
  ["m19 12-7 7-", [grow(0, 0.4, "12px 5px"), slide(0, -4)]],
  ["M12 5.5V19", [grow(0, 0.4, "12px 19px"), slide(0, 4)]],
  ["M5.99977 9.", [slide(0, -3.5)]],
  ["M9 6.65032C", [slide(-3.5, 3.5)]],
  ["M20.556 3.4", [null, slide(-3, 3)]],
  ["M2.99969 17", [null, slide(0, -5)]],
  ["M2.99994 17", [null, slide(0, 5)]],
  // Dots drop in one after the other, or draw apart.
  ["M6.00449 12", [grow(0.4, 0, "12px 12px")]],
  ["M11.9967 12", [grow(0, 0.4, "12px 12px")]],
  // Pushed in.
  ["M3 21L8 16", all(2, { move: (v) => `translate(${2.6 * v}px, ${-2.6 * v}px) rotate(${12 * v}deg)`, at: "8px 16px" })],
  ["M7.25 16.75", [slide(-1.8, -1.8), slide(1.4, 1.4)]],
  ["M14.525 21.", [slide(-2.4, -2.4, 0.04), slide(-2.4, 2.4)]],
  ["M12 1.35a4.", [null, slide(0, -2)]],
  // The sound goes out.
  ["M14.2 15.09", [grow(0.08, 0.08, "8px 12px"), grow(0.4, 0.4, "10px 12px", 0.04), grow(0.4, 0.4, "10px 12px", 0.09)]],
  ["M20.4879 15", all(2, turn(-200))],
  // The lid of the bin.
  ["M18.8516 16", [null, turn(-16, "19px 6px"), null]],
  ["M4.5 8H19.5", [turn(-9, "20px 8px"), slide(0, -2.4, 0.05), null]],
  ["M12 16V12", [null, grow(0, 0.6, "12px 16px"), slide(0, -2.6, 0.04)]],
  ["M9.5 8V14.5", [turn(-22, "12px 12px")]],
  ["M7 14L9 12C", [null, grow(0.7, 0.2, "7px 14px")]],
  ["M15 2L15.53", [turn(-70, "15px 8.8px"), turn(80, "7px 17px", 0.05)]],
  ["M6 9V19C6 2", [null, null, grow(0.7, 0, "10px 7px", 0.02), grow(0.7, 0, "10px 11px", 0.08)]],
];
const LETTERS = 11;
const BY_LINE = new Map(SIGNS.map(([starts, parts]) => [starts.slice(0, LETTERS), parts]));
const THREE_DOTS: Part[] = [slide(0, -4.5), slide(0, -4.5, 0.06), slide(0, -4.5, 0.12)];

export function partsOf(shapes: readonly { tag: string; d: string | null }[]): (Part | null)[] | null {
  for (const { d } of shapes) {
    // A short line is its own beginning.
    const parts = d === null ? undefined : BY_LINE.get(d.slice(0, LETTERS));
    if (parts) return parts;
  }
  return shapes.length === 3 && shapes.every((shape) => shape.tag === "circle") ? THREE_DOTS : null;
}

const STIFF = 21;
const DAMPED = 0.56;
const TURN = STIFF * Math.sqrt(1 - DAMPED * DAMPED);
/** Seconds to draw a sign out of place, and until the spring has come to rest. */
const DRAW = 0.09;
const REST = 0.66;

/** How far out of place a part is, `seconds` after it was touched. */
export function outAt(seconds: number): number {
  if (seconds < DRAW) return 1 - (1 - seconds / DRAW) ** 2;
  const since = seconds - DRAW;
  if (since >= REST) return 0;
  return Math.exp(-DAMPED * STIFF * since) * (Math.cos(TURN * since) + ((DAMPED * STIFF) / TURN) * Math.sin(TURN * since));
}

function play(element: Element, { move, at = "12px 12px", after = 0 }: Part): void {
  const length = DRAW + after + REST;
  const steps = Math.ceil(length * 60);
  element.animate(
    Array.from({ length: steps + 1 }, (_, step) => {
      const now = (step / steps) * length;
      // The later parts wait where they were drawn to.
      return { transform: move(now < DRAW ? outAt(now) : outAt(Math.max(DRAW, now - after))), transformOrigin: at };
    }),
    { duration: length * 1000 },
  );
}

const TOUCHED = 'button, a[href], [role="menuitem"], [role="menuitemradio"], [role="menuitemcheckbox"], [role="tab"], [role="option"]';
/** Anything else just gives a little under the finger. `scale` leaves a turn it already has alone. */
const GIVES = Array.from({ length: 46 }, (_, step) => ({ scale: String(1 - 0.17 * outAt((step / 45) * (DRAW + REST))) }));

function move(target: EventTarget | null, from: EventTarget | null, pressed: boolean): void {
  const on = target instanceof Element ? target.closest(TOUCHED) : null;
  if (!on || (from instanceof Node && on.contains(from)) || on.matches(":disabled, [aria-disabled=true], [data-disabled]")) return;
  const sign = on.querySelector("svg");
  // Signs that turn or tick have a movement of their own.
  if (!sign || sign.closest(TOUCHED) !== on || sign.matches(".animate-spin, .step-sign") || sign.clientWidth > 32) return;
  if (sign.getAnimations({ subtree: true }).length > 0 || prefersReducedMotion()) return;
  const shapes = [...sign.children];
  const parts = partsOf(shapes.map((shape) => ({ tag: shape.tagName, d: shape.getAttribute("d") })));
  if (parts) {
    // Some reach past their frame for a moment.
    sign.style.overflow = "visible";
    parts.forEach((part, index) => {
      const shape = shapes[index];
      if (part && shape) play(shape, part);
    });
  } else if (pressed) {
    sign.animate(GIVES, { duration: (DRAW + REST) * 1000 });
  }
}

/** Icons move when the pointer comes to what they stand on, and when it is pressed. */
export function watchIcons(): void {
  document.addEventListener(
    "pointerover",
    (event) => {
      if (event.pointerType !== "touch") move(event.target, event.relatedTarget, false);
    },
    { passive: true, capture: true },
  );
  document.addEventListener("click", (event) => move(event.target, null, true), { passive: true, capture: true });
}
