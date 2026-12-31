// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

type Line = { isWrapped: boolean; translateToString: (trimRight?: boolean) => string };
export type Screen = { length: number; getLine: (at: number) => Line | undefined };

/** The end of what a terminal shows, as text: a line broken only by the window's width is one line again. */
export function lastLines(screen: Screen, count: number): string {
  const lines: string[] = [];
  let tail = "";
  for (let at = screen.length - 1; at >= 0 && lines.length < count; at--) {
    const line = screen.getLine(at);
    if (!line) continue;
    // Its spaces at the end belong to the text while the next row goes on.
    const text = line.translateToString(tail === "") + tail;
    if (line.isWrapped) {
      tail = text;
      continue;
    }
    tail = "";
    // Below the prompt there is only the empty rest of the window.
    if (lines.length > 0 || text !== "") lines.push(text);
  }
  if (tail) lines.push(tail);
  return lines.reverse().join("\n");
}
