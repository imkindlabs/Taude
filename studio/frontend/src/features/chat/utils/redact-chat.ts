// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { prefersReducedMotion } from "@/features/settings/stores/appearance-custom-store";

export interface LineBox {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

const MAX_BARS = 90;
const SWEEP_MS = 170;
const STAGGER_MS = 140;

/** Pieces of text that stand on one line become one bar; words apart stay apart. */
export function joinLines(boxes: readonly LineBox[], gap = 14): LineBox[] {
  const sorted = [...boxes].sort((a, b) => a.top - b.top || a.left - b.left);
  const lines: LineBox[] = [];
  for (const box of sorted) {
    const middle = (box.top + box.bottom) / 2;
    const line = lines.find(
      (one) => middle > one.top && middle < one.bottom && box.left - one.right <= gap && one.left - box.right <= gap,
    );
    if (line) {
      line.left = Math.min(line.left, box.left);
      line.right = Math.max(line.right, box.right);
      line.top = Math.min(line.top, box.top);
      line.bottom = Math.max(line.bottom, box.bottom);
    } else lines.push({ ...box });
  }
  return lines;
}

function visibleLines(viewport: Element): LineBox[] {
  const view = viewport.getBoundingClientRect();
  const boxes: LineBox[] = [];
  for (const message of viewport.querySelectorAll("[data-role]")) {
    const place = message.getBoundingClientRect();
    if (place.bottom < view.top || place.top > view.bottom) continue;
    const walker = document.createTreeWalker(message, NodeFilter.SHOW_TEXT);
    const range = document.createRange();
    while (walker.nextNode()) {
      if (!walker.currentNode.textContent?.trim()) continue;
      // Labels only a screen reader finds have a place on screen, but nothing to cover.
      if (walker.currentNode.parentElement?.closest(".sr-only")) continue;
      range.selectNodeContents(walker.currentNode);
      for (const { left, top, right, bottom, width, height } of range.getClientRects()) {
        if (width < 3 || height < 6 || bottom < view.top || top > view.bottom) continue;
        boxes.push({ left, top, right, bottom });
      }
      if (boxes.length > MAX_BARS * 8) return joinLines(boxes);
    }
  }
  return joinLines(boxes);
}

/** Blacks out the lines on screen, then runs `leave`. Without motion, or with nothing to see, it just leaves. */
export function redactThen(leave: () => void): void {
  const viewport = document.querySelector(".aui-thread-viewport");
  const lines = viewport && !document.hidden && !prefersReducedMotion() ? visibleLines(viewport).slice(0, MAX_BARS) : [];
  if (!viewport || lines.length === 0) {
    leave();
    return;
  }
  const view = viewport.getBoundingClientRect();
  const sheet = document.createElement("div");
  sheet.setAttribute("aria-hidden", "true");
  sheet.className = "censor-sheet";
  for (const line of lines) {
    const bar = document.createElement("i");
    const height = line.bottom - line.top;
    bar.style.cssText = `left:${line.left - 3}px;top:${line.top + height * 0.08}px;width:${line.right - line.left + 6}px;height:${height * 0.88}px`;
    sheet.append(bar);
    bar.animate([{ transform: "scaleX(0)" }, { transform: "scaleX(1)" }], {
      duration: SWEEP_MS,
      delay: Math.max(0, Math.min(1, (line.top - view.top) / view.height)) * STAGGER_MS,
      easing: "cubic-bezier(.6,0,.2,1)",
      fill: "both",
    });
  }
  document.body.append(sheet);
  window.setTimeout(() => {
    try {
      leave();
    } finally {
      sheet.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 160, fill: "forwards" });
      window.setTimeout(() => sheet.remove(), 170);
    }
  }, SWEEP_MS + STAGGER_MS + 40);
}
