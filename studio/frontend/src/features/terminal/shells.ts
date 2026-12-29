// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** One shell for each folder. It runs on while its tab is out of sight, and ends when no chat has that tab any more. */

import { Channel, invoke } from "@tauri-apps/api/core";
import { FitAddon } from "@xterm/addon-fit";
import { WebLinksAddon } from "@xterm/addon-web-links";
import { type ITheme, Terminal } from "@xterm/xterm";
import "@xterm/xterm/css/xterm.css";
import { useBrowserStore } from "@/features/browser";
import { onChatAdopted } from "@/features/browser/store";
import { copyToClipboard } from "@/lib/copy-to-clipboard";
import { openLink } from "@/lib/open-link";
import { keyIsTheShells } from "./keys";

export type Words = { ended: string; failed: string };

export type Shell = {
  folder: string;
  element: HTMLElement;
  terminal: Terminal;
  fit: () => void;
  /** Colours and letters as the app has them now. */
  dress: () => void;
  chats: Set<string>;
  /** Puts text at the prompt, once there is one. */
  type: (text: string) => void;
  end: () => void;
};

const LET_GO_AFTER_MS = 2000;
const shells = new Map<string, Shell>();
const SCROLLBACK = 5000;
/** As code blocks have it. */
const CODE_FONT = '"Fira Code", ui-monospace, monospace';

const DARK = {
  black: "#4a4843",
  red: "#ed716a",
  green: "#86c081",
  yellow: "#dcb66e",
  blue: "#6ea8f5",
  magenta: "#c796d8",
  cyan: "#6fc4ca",
  white: "#d8d5ce",
  brightBlack: "#8b8880",
  brightRed: "#ff8e86",
  brightGreen: "#a2d89d",
  brightYellow: "#f0cd8a",
  brightBlue: "#93c0ff",
  brightMagenta: "#ddb0ec",
  brightCyan: "#92dbe0",
  brightWhite: "#ffffff",
} satisfies ITheme;
const LIGHT = {
  black: "#24231f",
  red: "#c0392f",
  green: "#2f7d3a",
  yellow: "#8f6407",
  blue: "#1d64c8",
  magenta: "#8a3fa3",
  cyan: "#0c7c85",
  white: "#6d6a63",
  brightBlack: "#8b8880",
  brightRed: "#d9483d",
  brightGreen: "#3b9148",
  brightYellow: "#a87713",
  brightBlue: "#2f74d8",
  brightMagenta: "#a052bb",
  brightCyan: "#168f99",
  brightWhite: "#24231f",
} satisfies ITheme;

let forgotten: Promise<unknown> | null = null;

/** The page may have been loaded anew, and then nobody can reach the shells of before. */
function forgetEarlier(): Promise<unknown> {
  forgotten ??= invoke("terminal_close", { id: null }).catch(() => undefined);
  return forgotten;
}

function look(): { theme: ITheme; fontSize: number; fontFamily: string } {
  const style = getComputedStyle(document.documentElement);
  const dark = document.documentElement.classList.contains("dark");
  const scale = Number.parseFloat(style.getPropertyValue("--ui-font-scale")) || 0.9375;
  const text = style.getPropertyValue("--foreground").trim();
  const ground = style.getPropertyValue("--background").trim();
  return {
    fontSize: Math.round(14 * scale * 2) / 2,
    fontFamily: style.getPropertyValue("--custom-code-font").trim() || CODE_FONT,
    theme: {
      ...(dark ? DARK : LIGHT),
      background: ground,
      foreground: text,
      cursor: text,
      cursorAccent: ground,
      selectionBackground: dark ? "#6ea8f54d" : "#1d64c833",
    },
  };
}

export function shellOf(folder: string, words: Words): Shell {
  const known = shells.get(folder);
  if (known) return known;

  const element = document.createElement("div");
  element.className = "terminal-shell";
  const terminal = new Terminal({ ...look(), scrollback: SCROLLBACK, cursorBlink: true, cursorStyle: "bar", lineHeight: 1.25 });
  const fitting = new FitAddon();
  terminal.loadAddon(fitting);
  terminal.loadAddon(new WebLinksAddon((_event, url) => openLink(url)));
  terminal.attachCustomKeyEventHandler((event) => {
    if (event.type !== "keydown") return true;
    const does = keyIsTheShells(event, terminal.hasSelection());
    if (does === "copy") {
      void copyToClipboard(terminal.getSelection());
      terminal.clearSelection();
      event.preventDefault();
    }
    // Bleep's own shortcuts listen on the window.
    if (does !== "app") event.stopPropagation();
    return does === "shell";
  });

  let id: number | null = null;
  let gone = false;
  let starting = false;
  let waiting = "";

  const send = (text: string) => {
    if (id !== null) void invoke("terminal_write", { id, text }).catch(() => undefined);
  };

  const start = async () => {
    if (starting || gone) return;
    starting = true;
    await forgetEarlier();
    const output = new Channel<ArrayBuffer>();
    let mine: number | null = null;
    let unseen = 0;
    output.onmessage = (part) => {
      if (gone) return;
      const bytes = new Uint8Array(part);
      if (bytes.length === 0) {
        id = null;
        terminal.write(`\r\n\x1b[90m${words.ended}\x1b[0m\r\n`);
        return;
      }
      terminal.write(bytes, () => {
        unseen += bytes.length;
        if (mine === null) return;
        void invoke("terminal_seen", { id: mine, bytes: unseen }).catch(() => undefined);
        unseen = 0;
      });
    };
    try {
      mine = await invoke<number>("terminal_open", { folder, cols: terminal.cols, rows: terminal.rows, output });
      id = mine;
      if (gone) void invoke("terminal_close", { id }).catch(() => undefined);
      else if (waiting) send(waiting);
      waiting = "";
    } catch (error) {
      terminal.write(`\r\n\x1b[31m${words.failed}: ${String(error)}\x1b[0m\r\n`);
    }
    starting = false;
  };

  terminal.onData((text) => {
    if (id !== null) send(text);
    else if (text.includes("\r")) void start();
  });
  terminal.onResize(({ cols, rows }) => {
    if (id !== null) void invoke("terminal_resize", { id, cols, rows }).catch(() => undefined);
  });

  // The width of a letter is measured once, so the font has to be there first.
  let lettersThere = false;
  void document.fonts.load(`14px ${look().fontFamily}`).catch(() => undefined).then(() => {
    lettersThere = true;
    shell.fit();
  });
  let opened = false;
  let begun = false;
  const shell: Shell = {
    folder,
    element,
    terminal,
    chats: new Set(),
    fit: () => {
      if (gone || !lettersThere || !element.isConnected || element.clientWidth === 0) return;
      if (!opened) {
        opened = true;
        terminal.open(element);
        terminal.focus();
      }
      fitting.fit();
      if (!begun) {
        begun = true;
        void start();
      }
    },
    dress: () => {
      Object.assign(terminal.options, look());
      shell.fit();
    },
    type: (text) => {
      if (id !== null) return send(text);
      waiting = text;
      if (begun) void start();
    },
    end: () => {
      gone = true;
      shells.delete(folder);
      if (id !== null) void invoke("terminal_close", { id }).catch(() => undefined);
      terminal.dispose();
      element.remove();
    },
  };
  shells.set(folder, shell);
  watchTabs();
  return shell;
}

function hasTerminalTab(chat: string): boolean {
  return useBrowserStore
    .getState()
    .tabs.some((tab) => tab.chat === chat && tab.history.some((entry) => entry.kind === "surface" && entry.surface === "terminal"));
}

let watching = false;
let later: ReturnType<typeof setTimeout> | undefined;

/** A tab moves to another key when its chat is saved, so a shell is let go of a little later. */
function watchTabs(): void {
  if (watching) return;
  watching = true;
  // A new page takes the name of its chat with the first message; its shell goes along, also with the panel closed.
  onChatAdopted((from, to) => {
    for (const shell of shells.values()) if (shell.chats.delete(from)) shell.chats.add(to);
  });
  useBrowserStore.subscribe((state, before) => {
    if (state.tabs === before.tabs) return;
    clearTimeout(later);
    later = setTimeout(() => {
      for (const shell of [...shells.values()]) {
        for (const chat of shell.chats) if (!hasTerminalTab(chat)) shell.chats.delete(chat);
        if (shell.chats.size === 0 && !shell.element.isConnected) shell.end();
      }
    }, LET_GO_AFTER_MS);
  });
}
