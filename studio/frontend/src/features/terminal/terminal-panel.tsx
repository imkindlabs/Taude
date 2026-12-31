// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { type ReactElement, useEffect, useRef } from "react";
import { useBrowserStore } from "@/features/browser";
import { useT } from "@/i18n";
import { shellOf } from "./shells";
import { useTypeIn } from "./type-in";

export function TerminalPanel({ folder, active }: { folder: string; active: boolean }): ReactElement {
  const t = useT();
  const place = useRef<HTMLDivElement>(null);
  const chat = useBrowserStore((state) => state.chat);
  const words = useRef({ ended: "", failed: "" });
  words.current = { ended: t("browser.surfaces.terminalEnded"), failed: t("browser.surfaces.terminalFailed") };

  useEffect(() => {
    const here = place.current;
    if (!here || !active) return;
    const shell = shellOf(folder, words.current);
    shell.chats.add(chat);
    here.append(shell.element);
    shell.dress();
    shell.terminal.focus();
    const size = new ResizeObserver(() => shell.fit());
    size.observe(here);
    const theme = new MutationObserver(() => shell.dress());
    theme.observe(document.documentElement, { attributes: true, attributeFilter: ["class", "style", "data-palette"] });
    return () => {
      size.disconnect();
      theme.disconnect();
      shell.element.remove();
    };
  }, [folder, active, chat]);

  const text = useTypeIn((state) => state.text);
  useEffect(() => {
    if (!active || text === null) return;
    const shell = shellOf(folder, words.current);
    shell.type(text);
    shell.terminal.focus();
    useTypeIn.setState({ text: null });
  }, [folder, active, text]);

  return <div ref={place} className="terminal-place" />;
}
