// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

const HIT = "settings-search-hit";
const NAME = "settings-search-name";
/** Just before the 2.4 s marking in index.css ends, or it would show once more. */
const HIT_MS = 2350;

let undo: (() => void) | null = null;

/** A section's name stands above its rows, so only that line is marked, not the whole section. */
function lineOf(target: HTMLElement): { line: HTMLElement; name: HTMLElement } {
  const label = target.dataset.settingsLabel ?? "";
  const names = target.matches("h1, h2, h3")
    ? [target]
    : [...target.querySelectorAll<HTMLElement>("[data-settings-name], h1, h2, h3")];
  const name = names.find((el) => el.textContent?.trim().startsWith(label)) ?? names[0] ?? target;
  return { line: name.matches("h1, h2, h3") ? name : target, name };
}

/** Brings a found setting into view and marks it for a moment: a yellow wash and a wavy line. */
export function markSettingsHit(target: HTMLElement): void {
  undo?.();
  const { line, name } = lineOf(target);
  const still = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
  line.scrollIntoView({ behavior: still ? "auto" : "smooth", block: "center" });
  line.classList.add(HIT);
  name.classList.add(NAME);
  const timer = window.setTimeout(() => undo?.(), HIT_MS);
  undo = () => {
    window.clearTimeout(timer);
    line.classList.remove(HIT);
    name.classList.remove(NAME);
    undo = null;
    // Read the size, so marking the same row again starts over.
    void line.offsetWidth;
  };
}
