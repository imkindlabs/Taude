// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { persist } from "zustand/middleware";
import { createStore } from "zustand/vanilla";

import type { ChatFile } from "../src/features/chat/lib/chat-files.ts";
import { withoutFolderFiles } from "../src/features/chat/lib/chat-summary.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

type Column = {
  useActivitySidebarFits: () => boolean;
  useActivityOpen: (hasSteps: boolean) => boolean;
  chooseActivity: (open: boolean) => void;
};

/** The column's store, read without React. A new load is a new start of the app. */
function load(mode: () => string, taken: () => string = () => ""): Column {
  const store = (select: (s: object) => unknown) => select({ [taken()]: true });
  return loadWithStubs<Column>(new URL("../src/features/chat/stores/activity-sidebar-store.ts", import.meta.url), {
    zustand: {
      create: () => (init: Parameters<typeof createStore>[0]) => {
        const kept = createStore(init);
        return Object.assign((select: (s: unknown) => unknown) => select(kept.getState()), kept);
      },
    },
    "zustand/middleware": { persist },
    "@/hooks/use-mobile": { useIsTightForActivity: () => taken() === "tight" },
    "@/features/browser": { useBrowserStore: store },
    "./chat-runtime-store": { useChatRuntimeStore: store },
    "./workspace-mode-store": {
      useWorkspaceModeStore: Object.assign((select: (s: object) => unknown) => select({ mode: mode() }), {
        getState: () => ({ mode: mode() }),
      }),
    },
  });
}

test("the sidebar gives way to run settings, the side panel and a small window", () => {
  let taken = "";
  const { useActivitySidebarFits } = load(() => "chat", () => taken);
  for (taken of ["", "tight", "settingsPanelOpen", "open"]) assert.equal(useActivitySidebarFits(), !taken, taken);
});

test("it opens by itself in Code only, with the first step, and a choice holds on its own side after a restart", () => {
  const saved = new Map<string, string>();
  Object.assign(globalThis, {
    window: {
      localStorage: {
        getItem: (key: string) => saved.get(key) ?? null,
        setItem: (key: string, value: string) => saved.set(key, value),
      },
    },
  });
  try {
    let mode = "code";
    const open = ({ useActivityOpen }: Column) =>
      ["chat", "code"].map((side) => {
        mode = side;
        return [useActivityOpen(false), useActivityOpen(true)];
      });
    const first = load(() => mode);
    assert.deepEqual(open(first), [[false, false], [false, true]]);
    mode = "code";
    first.chooseActivity(false);
    assert.deepEqual(open(first), [[false, false], [false, false]]);
    const second = load(() => mode);
    assert.deepEqual(open(second), [[false, false], [false, false]]);
    mode = "chat";
    second.chooseActivity(true);
    assert.deepEqual(open(load(() => mode)), [[true, true], [false, false]]);
  } finally {
    Reflect.deleteProperty(globalThis, "window");
  }
});

test("a person's own files are not outputs of the chat", () => {
  const file = (name: string, messageId: string | null, sessionId = "folder") => ({ messageId, sandbox: { name, sessionId } }) as ChatFile;
  const kept = [file("notes.md", null), file("made.csv", "m1"), file("plot.png", null, "chat")];
  assert.deepEqual(withoutFolderFiles([file("README.md", null), ...kept], "folder", new Set(["notes.md"])), kept);
});
