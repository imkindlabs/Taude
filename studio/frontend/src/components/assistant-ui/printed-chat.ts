// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** On everything between the page and the conversation while it is printed (index.css, "Printed chat"). */
export const PRINT_PATH = "data-print-path";
export const PRINTING = "data-printing-chat";

/** Marks the way from the page down to the conversation. Returns what takes the marks off again. */
export function openForPrint(viewport: HTMLElement): () => void {
  const page = viewport.ownerDocument.documentElement;
  const path: Element[] = [];
  for (let at: Element | null = viewport; at && at !== page; at = at.parentElement) path.push(at);
  for (const part of path) part.setAttribute(PRINT_PATH, "");
  page.setAttribute(PRINTING, "");
  // Paper is white, whatever the screen is.
  const dark = page.classList.contains("dark");
  const scheme = page.style.colorScheme;
  if (dark) {
    page.classList.remove("dark");
    page.style.colorScheme = "light";
  }
  return () => {
    for (const part of path) part.removeAttribute(PRINT_PATH);
    page.removeAttribute(PRINTING);
    if (!dark) return;
    page.classList.add("dark");
    page.style.colorScheme = scheme;
  };
}

/** Ctrl+P prints the conversation on the screen, all of it, and nothing of the window around it. */
export function watchPrinting(viewport: HTMLElement): () => void {
  let close: (() => void) | null = null;
  const before = () => {
    if (close || viewport.clientHeight === 0 || viewport.closest("[inert]")) return;
    close = openForPrint(viewport);
  };
  const after = () => {
    close?.();
    close = null;
  };
  window.addEventListener("beforeprint", before);
  window.addEventListener("afterprint", after);
  return () => {
    after();
    window.removeEventListener("beforeprint", before);
    window.removeEventListener("afterprint", after);
  };
}
