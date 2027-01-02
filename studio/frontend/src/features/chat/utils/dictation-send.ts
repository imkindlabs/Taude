// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { DictationPhase } from "../adapters/dictation-progress.ts";

/** What Enter does while somebody dictates: it ends the recording, and pressed again, or with Shift, it
 *  sends as soon as the last words are there. Null leaves the key to the message box. */
export function dictationKey(
  event: Pick<KeyboardEvent, "key" | "shiftKey" | "ctrlKey" | "metaKey" | "altKey" | "isComposing" | "keyCode" | "repeat">,
  phase: DictationPhase,
): "stop" | "send" | "ignore" | null {
  if (event.key !== "Enter" || event.ctrlKey || event.metaKey || event.altKey) return null;
  // The Enter that takes a word from an input method.
  if (event.isComposing || event.keyCode === 229) return null;
  if (phase !== "recording" && phase !== "transcribing") return null;
  if (event.repeat) return "ignore";
  return event.shiftKey || phase === "transcribing" ? "send" : "stop";
}

/** Only when the recording added text, so silence never sends a half-finished draft. */
export function dictationProducedText(before: string, after: string): boolean {
  const trimmed = after.trim();
  return trimmed.length > 0 && trimmed !== before.trim();
}

export function dictationSendBlocked(state: {
  composerDisabled: boolean;
  uploading: boolean;
  researchActive: boolean;
  runActive: boolean;
  queueDisabled: boolean;
  hasOverlay: boolean;
  hasAttachments: boolean;
  hasPendingAudio: boolean;
}): boolean {
  if (state.composerDisabled || state.uploading || state.researchActive) {
    return true;
  }
  if (!state.runActive) return false;
  return (
    state.queueDisabled ||
    state.hasOverlay ||
    state.hasAttachments ||
    state.hasPendingAudio
  );
}

/** Refuse on a thread switch or silence; an attached clip always sends. */
export function shouldSubmitDictation(input: {
  originComposer: string;
  currentComposer: string;
  /** The recording itself was to go to the model. */
  recordedClip?: boolean;
  producedClip?: boolean;
  baseText: string;
  text: string;
}): boolean {
  if (input.originComposer !== input.currentComposer) return false;
  if (input.producedClip) return true;
  // Taken out of the message again while it waited.
  if (input.recordedClip) return false;
  return dictationProducedText(input.baseText, input.text);
}

export function clipStillAttached(
  clip: File | null,
  attachments: readonly { file?: File }[],
): boolean {
  return clip !== null && attachments.some((attachment) => attachment.file === clip);
}
