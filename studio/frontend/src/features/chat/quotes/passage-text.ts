// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

const FORMULA = ".katex";
const SOURCE = 'annotation[encoding="application/x-tex"]';

/** A formula is picked whole: half of one has no source to quote. */
export function takeWholeFormulas(range: Range): void {
  const formulaAt = (node: Node) =>
    (node instanceof Element ? node : node.parentElement)?.closest(FORMULA);
  const first = formulaAt(range.startContainer);
  const last = formulaAt(range.endContainer);
  if (first) range.setStartBefore(first);
  if (last) range.setEndAfter(last);
}

/** The passage with each formula as its TeX source, or null when it has none and reads fine as it is. */
export function textWithFormulas(range: Range): string | null {
  const copy = document.createElement("div");
  copy.append(range.cloneContents());
  const formulas = copy.querySelectorAll(FORMULA);
  if (formulas.length === 0) return null;
  for (const formula of formulas) {
    const source = formula.querySelector(SOURCE)?.textContent?.trim();
    if (!source) continue;
    const display = formula.closest(".katex-display");
    (display ?? formula).replaceWith(display ? `\n$$${source}$$\n` : `$${source}$`);
  }
  // innerText keeps the line breaks between blocks, but only for something laid out.
  copy.setAttribute("aria-hidden", "true");
  copy.style.cssText = "position:fixed;left:-99999px;top:0;width:60rem;pointer-events:none";
  document.body.append(copy);
  const text = copy.innerText;
  copy.remove();
  return text;
}
