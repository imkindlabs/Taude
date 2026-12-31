// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { ExportedMessageRepository, useAui } from "@assistant-ui/react";
import { create } from "zustand";
import { COMPOSER_INPUT_SELECTOR } from "@/features/settings/hooks/use-shortcut";
import { rewindChatThread } from "../api/rewind-api";
import { type RewindResult, rewindChangedCount } from "./rewind";
import { REWIND_NOTE, rewindNote } from "./rewind-note";

type Aui = ReturnType<typeof useAui>;

export interface Rewound {
  /** The message the chat ends with now; null when it went back to the very beginning. */
  at: string | null;
  /** The chat as it was. */
  before: ExportedMessageRepository;
  draft: string;
  /** What was put into the message box. */
  text: string;
  /** Files that were put back, and what puts them forward again. */
  files: number;
  undoTurn: string | null;
}

/** By thread list item, until the next message is sent. In memory: a reload brings the chat back too. */
export const useRewound = create<{ byThread: Record<string, Rewound> }>(() => ({ byThread: {} }));

export const isRewound = (thread: string): boolean => thread in useRewound.getState().byThread;

export function forgetRewound(thread: string): void {
  useRewound.setState(({ byThread: { [thread]: _gone, ...byThread } }) => ({ byThread }));
}

const focusBox = () => document.querySelector<HTMLTextAreaElement>(COMPOSER_INPUT_SELECTOR)?.focus();

function show(aui: Aui, repo: ExportedMessageRepository, head: string | null): void {
  if (head === null) aui.thread().reset();
  else aui.thread().import({ ...repo, headId: head });
}

/** Takes a message and all after it out of the chat, and puts its words back into the message box. */
export function rewindConversation(
  aui: Aui,
  messageId: string,
  files: { result: RewindResult | null; kept: boolean },
): boolean {
  const before = aui.thread().export();
  const item = before.messages.find(({ message }) => message.id === messageId);
  if (item?.message.role !== "user") return false;
  const composer = aui.composer();
  const draft = composer.getState().text;
  const text = item.message.content
    .map((part) => (part.type === "text" ? part.text : ""))
    .join("\n")
    .trim();
  const at = item.parentId ?? null;
  show(aui, before, at);
  composer.setText(text);
  for (const { id, type, name, contentType, content } of item.message.attachments ?? []) {
    // One that this model does not take stays behind, as it would when sent anew.
    void composer.addAttachment({ id, type, name, contentType, content: [...(content ?? [])] }).catch(() => undefined);
  }
  const note = rewindNote(files.result, files.kept);
  composer.setQuote(note ? { text: note, messageId: REWIND_NOTE } : undefined);
  const undone = files.result && !files.kept ? files.result : null;
  const thread = aui.threadListItem().getState().id;
  useRewound.setState(({ byThread }) => ({
    byThread: {
      ...byThread,
      [thread]: {
        at,
        before,
        draft,
        text,
        files: undone ? rewindChangedCount(undone) : 0,
        undoTurn: undone?.undo_turn_id ?? null,
      },
    },
  }));
  requestAnimationFrame(focusBox);
  return true;
}

/** Everything as before: the chat, the message box, and the files. Throws when the files cannot be put forward. */
export async function undoRewind(aui: Aui): Promise<void> {
  const { id, remoteId } = aui.threadListItem().getState();
  const rewound = useRewound.getState().byThread[id];
  if (!rewound) return;
  if (rewound.undoTurn && remoteId) {
    const back = await rewindChatThread(remoteId, { turn_ids: [rewound.undoTurn], dry_run: false });
    if (rewindChangedCount(back) === 0) throw new Error();
  }
  show(aui, rewound.before, rewound.before.headId ?? null);
  const composer = aui.composer();
  composer.setQuote(undefined);
  if (composer.getState().text === rewound.text) {
    composer.setText(rewound.draft);
    await composer.clearAttachments();
  }
  forgetRewound(id);
}
