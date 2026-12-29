// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { adoptCurrentDraft } from "../utils/composer-draft.ts";
import { persist } from "zustand/middleware";
import { syncAcrossWindows } from "../../../lib/sync-across-windows.ts";
import { isTauri } from "../../../lib/api-base.ts";
import {
  type ComposerSendShortcut,
  type ComposerFollowUpBehavior,
  normalizeComposerPreferences,
} from "../utils/composer-preferences.ts";
import {
  PASTED_TEXT_DEFAULT_MIN_CHARS,
  PASTED_TEXT_THRESHOLD_CHOICES,
} from "../utils/pasted-text.ts";
import {
  DEFAULT_THINKING_VISIBILITY,
  DEFAULT_TOOL_VISIBILITY,
  type DisplayVisibility,
  migrateVisibility,
} from "../utils/display-visibility.ts";
import {
  DEFAULT_GENERATION_STATS_UPDATES,
  type GenerationStatsUpdates,
  normaliseGenerationStatsUpdates,
} from "../lib/live-generation-stats.ts";

export const REWIND_FILES = ["ask", "undo", "keep"] as const;
export type RewindFiles = (typeof REWIND_FILES)[number];
export const OPEN_PULLS = ["off", "draft", "ready"] as const;
export type OpenPulls = (typeof OPEN_PULLS)[number];
/** As TRIES in the server's project_pull_auto.py. */
export const FIX_TRIES = 3;

export const ARCHIVE_UNUSED_DAYS = [0, 7, 14, 30, 90] as const;
export type ArchiveUnusedDays = (typeof ARCHIVE_UNUSED_DAYS)[number];

function normaliseArchiveUnusedDays(value: unknown): ArchiveUnusedDays {
  return ARCHIVE_UNUSED_DAYS.find((days) => days === value) ?? 0;
}

/** Beside the project's folder, or in a folder of its own inside it. */
export type SeparateCopies = "beside" | "inside";

const PREFIX_CHARS = 40;

/** What git and the server take as the first part of a branch name. */
export function cleanBranchPrefix(value: unknown): string {
  if (typeof value !== "string") return "";
  return value
    .trim()
    .replace(/\s+/g, "-")
    .replace(/[^\p{L}\p{N}_/-]/gu, "")
    .replace(/\/{2,}/g, "/")
    .slice(0, PREFIX_CHARS)
    .replace(/^[/-]+|\/+$/g, "");
}

export interface ChatPreferencesState {
  shareComposerDraft: boolean;
  setShareComposerDraft: (value: boolean) => void;
  plainTextComposer: boolean;
  setPlainTextComposer: (value: boolean) => void;
  showContextWindowUsage: boolean;
  setShowContextWindowUsage: (value: boolean) => void;
  sendShortcut: ComposerSendShortcut;
  setSendShortcut: (value: ComposerSendShortcut) => void;
  followUpBehavior: ComposerFollowUpBehavior;
  setFollowUpBehavior: (value: ComposerFollowUpBehavior) => void;
  confirmDeleteChats: boolean;
  setConfirmDeleteChats: (value: boolean) => void;
  alwaysDeleteChatFiles: boolean;
  setAlwaysDeleteChatFiles: (value: boolean) => void;
  /** Days without a new message after which a chat is archived; 0 is never. */
  archiveUnusedDays: ArchiveUnusedDays;
  setArchiveUnusedDays: (value: ArchiveUnusedDays) => void;
  /** In front of the branches a model makes: `bleep` gives `bleep/fix-login`. Empty is none. */
  branchPrefix: string;
  setBranchPrefix: (value: string) => void;
  separateCopies: SeparateCopies;
  setSeparateCopies: (value: SeparateCopies) => void;
  /** Files that were changed after the message a chat is rewound to. */
  rewindFiles: RewindFiles;
  setRewindFiles: (value: RewindFiles) => void;
  /** Archive a chat once its pull request is merged or closed. */
  archiveAfterPull: boolean;
  setArchiveAfterPull: (value: boolean) => void;
  /** Open one when a turn leaves new commits on a branch of its own. The server does it, for a phone's turns too. */
  openPulls: OpenPulls;
  setOpenPulls: (value: OpenPulls) => void;
  /** Send the chat to its failed checks, and what it changes to the pull request. */
  fixPulls: boolean;
  setFixPulls: (value: boolean) => void;
  showResponseModel: boolean;
  setShowResponseModel: (value: boolean) => void;
  showLinkPreviews: boolean;
  setShowLinkPreviews: (value: boolean) => void;
  replyTimes: boolean;
  setReplyTimes: (value: boolean) => void;
  showGenerationDetails: boolean;
  setShowGenerationDetails: (value: boolean) => void;
  generationStatsUpdates: GenerationStatsUpdates;
  setGenerationStatsUpdates: (value: GenerationStatsUpdates) => void;
  thinkingVisibility: DisplayVisibility;
  setThinkingVisibility: (value: DisplayVisibility) => void;
  toolVisibility: DisplayVisibility;
  setToolVisibility: (value: DisplayVisibility) => void;
  foldToolActivityIntoThinking: boolean;
  setFoldToolActivityIntoThinking: (value: boolean) => void;
  /** Not `followUpQuestions`: that was off for everyone and is in every saved copy. */
  asksQuestions: boolean;
  setAsksQuestions: (value: boolean) => void;
  /** A grey guess in the empty message box after an answer. */
  suggestNextMessage: boolean;
  setSuggestNextMessage: (value: boolean) => void;
  /** A line under the last answer about where the chat stands, for a user who was away. */
  recapWhenBack: boolean;
  setRecapWhenBack: (value: boolean) => void;
  pastedTextMinChars: number;
  setPastedTextMinChars: (value: number) => void;
  autoScrollWhileGenerating: boolean;
  setAutoScrollWhileGenerating: (value: boolean) => void;
  notifyWhenReplyFinishes: boolean;
  setNotifyWhenReplyFinishes: (value: boolean) => void;
  filesPanelCollapsed: boolean;
  setFilesPanelCollapsed: (value: boolean) => void;
  /** New chat composer height, 0 (top) to 100 (docked at the bottom). */
  newChatComposerPosition: number;
  setNewChatComposerPosition: (value: number) => void;
  showTurnNavigation: boolean;
  setShowTurnNavigation: (value: boolean) => void;
  richTextPaste: boolean;
  setRichTextPaste: (value: boolean) => void;
  temporaryChatByDefault: boolean;
  setTemporaryChatByDefault: (value: boolean) => void;
}

export const COMPOSER_POSITION_MIDDLE = 50;
// Above the middle so a picker opening down fits; higher on the web, where browser chrome takes height.
export const COMPOSER_POSITION_DEFAULT = isTauri ? 45 : 40;
/** Either platform's default: settings sync between them, and web records from before 40 hold 45. */
export function isDefaultComposerPosition(value: number): boolean {
  return value === 45 || value === 40;
}
export const COMPOSER_POSITION_BOTTOM = 100;
// Records from the old on/off setting carry only newChatComposerAtBottom.
export function normaliseComposerPosition(value: unknown, legacyBottom = false): number {
  if (typeof value === "number" && Number.isFinite(value))
    return Math.max(0, Math.min(COMPOSER_POSITION_BOTTOM, Math.round(value)));
  return legacyBottom ? COMPOSER_POSITION_BOTTOM : COMPOSER_POSITION_DEFAULT;
}

// A stale stored value would leave the dropdown blank and unfixable.
function normalisePastedTextMinChars(value: unknown): number {
  return PASTED_TEXT_THRESHOLD_CHOICES.includes(
    value as (typeof PASTED_TEXT_THRESHOLD_CHOICES)[number],
  )
    ? (value as number)
    : PASTED_TEXT_DEFAULT_MIN_CHARS;
}

export const useChatPreferencesStore = create<ChatPreferencesState>()(
  persist(
    (set) => ({
      ...normalizeComposerPreferences(null),
      shareComposerDraft: false,
      setShareComposerDraft: (shareComposerDraft) => set({ shareComposerDraft }),
      setPlainTextComposer: (plainTextComposer) => set({ plainTextComposer }),
      setShowContextWindowUsage: (showContextWindowUsage) =>
        set({ showContextWindowUsage }),
      setSendShortcut: (sendShortcut) => set({ sendShortcut }),
      setFollowUpBehavior: (followUpBehavior) => set({ followUpBehavior }),
      confirmDeleteChats: true,
      setConfirmDeleteChats: (confirmDeleteChats) =>
        set({ confirmDeleteChats }),
      alwaysDeleteChatFiles: false,
      setAlwaysDeleteChatFiles: (alwaysDeleteChatFiles) =>
        set({ alwaysDeleteChatFiles }),
      archiveUnusedDays: 0,
      setArchiveUnusedDays: (archiveUnusedDays) => set({ archiveUnusedDays }),
      branchPrefix: "",
      setBranchPrefix: (value) => set({ branchPrefix: cleanBranchPrefix(value) }),
      separateCopies: "beside",
      setSeparateCopies: (separateCopies) => set({ separateCopies }),
      rewindFiles: "ask",
      setRewindFiles: (rewindFiles) => set({ rewindFiles }),
      archiveAfterPull: false,
      setArchiveAfterPull: (archiveAfterPull) => set({ archiveAfterPull }),
      openPulls: "off",
      setOpenPulls: (openPulls) => set({ openPulls }),
      fixPulls: false,
      setFixPulls: (fixPulls) => set({ fixPulls }),
      showResponseModel: false,
      setShowResponseModel: (showResponseModel) => set({ showResponseModel }),
      showLinkPreviews: true,
      setShowLinkPreviews: (showLinkPreviews) => set({ showLinkPreviews }),
      replyTimes: true,
      setReplyTimes: (replyTimes) => set({ replyTimes }),
      showGenerationDetails: false,
      setShowGenerationDetails: (showGenerationDetails) =>
        set({ showGenerationDetails }),
      generationStatsUpdates: DEFAULT_GENERATION_STATS_UPDATES,
      setGenerationStatsUpdates: (value) =>
        set({ generationStatsUpdates: normaliseGenerationStatsUpdates(value) }),
      thinkingVisibility: DEFAULT_THINKING_VISIBILITY,
      setThinkingVisibility: (thinkingVisibility) =>
        set({ thinkingVisibility }),
      toolVisibility: DEFAULT_TOOL_VISIBILITY,
      setToolVisibility: (toolVisibility) => set({ toolVisibility }),
      foldToolActivityIntoThinking: false,
      setFoldToolActivityIntoThinking: (foldToolActivityIntoThinking) =>
        set({ foldToolActivityIntoThinking }),
      asksQuestions: true,
      setAsksQuestions: (asksQuestions) => set({ asksQuestions }),
      suggestNextMessage: true,
      setSuggestNextMessage: (suggestNextMessage) => set({ suggestNextMessage }),
      recapWhenBack: true,
      setRecapWhenBack: (recapWhenBack) => set({ recapWhenBack }),
      pastedTextMinChars: PASTED_TEXT_DEFAULT_MIN_CHARS,
      setPastedTextMinChars: (pastedTextMinChars) =>
        set({ pastedTextMinChars }),
      autoScrollWhileGenerating: true,
      setAutoScrollWhileGenerating: (autoScrollWhileGenerating) =>
        set({ autoScrollWhileGenerating }),
      notifyWhenReplyFinishes: false,
      setNotifyWhenReplyFinishes: (notifyWhenReplyFinishes) =>
        set({ notifyWhenReplyFinishes }),
      filesPanelCollapsed: false,
      setFilesPanelCollapsed: (filesPanelCollapsed) =>
        set({ filesPanelCollapsed }),
      newChatComposerPosition: COMPOSER_POSITION_DEFAULT,
      setNewChatComposerPosition: (value) =>
        set({ newChatComposerPosition: normaliseComposerPosition(value) }),
      showTurnNavigation: true,
      setShowTurnNavigation: (showTurnNavigation) => set({ showTurnNavigation }),
      richTextPaste: true,
      setRichTextPaste: (richTextPaste) => set({ richTextPaste }),
      temporaryChatByDefault: false,
      setTemporaryChatByDefault: (temporaryChatByDefault) =>
        set({ temporaryChatByDefault }),
    }),
    {
      name: "unsloth_chat_preferences",
      // v0 stored the old off default for everyone, so it cannot tell a choice from the default.
      version: 1,
      migrate: (persisted) => persisted,
      merge: (persisted, current) => {
        const saved = persisted as Partial<ChatPreferencesState> | undefined;
        // Records written before the three-state settings carry two booleans instead.
        const legacy = persisted as
          | {
              collapseThinkingByDefault?: unknown;
              collapseToolActivityByDefault?: unknown;
            }
          | undefined;
        return {
          ...current,
          ...normalizeComposerPreferences(saved),
          shareComposerDraft: saved?.shareComposerDraft === true,
          confirmDeleteChats: saved?.confirmDeleteChats ?? true,
          alwaysDeleteChatFiles: saved?.alwaysDeleteChatFiles ?? false,
          archiveUnusedDays: normaliseArchiveUnusedDays(saved?.archiveUnusedDays),
          branchPrefix: cleanBranchPrefix(saved?.branchPrefix),
          separateCopies: saved?.separateCopies === "inside" ? "inside" : "beside",
          rewindFiles: REWIND_FILES.find((choice) => choice === saved?.rewindFiles) ?? "ask",
          archiveAfterPull: saved?.archiveAfterPull === true,
          openPulls: OPEN_PULLS.find((choice) => choice === saved?.openPulls) ?? "off",
          fixPulls: saved?.fixPulls === true,
          showResponseModel: saved?.showResponseModel ?? false,
          showLinkPreviews: saved?.showLinkPreviews !== false,
          replyTimes: saved?.replyTimes !== false,
          showGenerationDetails: saved?.showGenerationDetails === true,
          generationStatsUpdates: normaliseGenerationStatsUpdates(
            saved?.generationStatsUpdates,
          ),
          thinkingVisibility: migrateVisibility(
            saved?.thinkingVisibility,
            legacy?.collapseThinkingByDefault,
            DEFAULT_THINKING_VISIBILITY,
          ),
          toolVisibility: migrateVisibility(
            saved?.toolVisibility,
            legacy?.collapseToolActivityByDefault,
            DEFAULT_TOOL_VISIBILITY,
          ),
          foldToolActivityIntoThinking:
            saved?.foldToolActivityIntoThinking ?? false,
          asksQuestions: saved?.asksQuestions !== false,
          suggestNextMessage: saved?.suggestNextMessage !== false,
          recapWhenBack: saved?.recapWhenBack !== false,
          pastedTextMinChars: normalisePastedTextMinChars(
            saved?.pastedTextMinChars,
          ),
          autoScrollWhileGenerating: saved?.autoScrollWhileGenerating ?? true,
          notifyWhenReplyFinishes: saved?.notifyWhenReplyFinishes === true,
          filesPanelCollapsed: saved?.filesPanelCollapsed === true,
          showTurnNavigation: saved?.showTurnNavigation !== false,
          richTextPaste: saved?.richTextPaste !== false,
          temporaryChatByDefault: saved?.temporaryChatByDefault === true,
          newChatComposerPosition: normaliseComposerPosition(
            saved?.newChatComposerPosition,
            (persisted as { newChatComposerAtBottom?: unknown } | undefined)
              ?.newChatComposerAtBottom === true,
          ),
        };
      },
    },
  ),
);

syncAcrossWindows(useChatPreferencesStore);
// Here, not in the setter: another window's switch arrives as a rehydrate, which skips setters.
useChatPreferencesStore.subscribe((state, prev) => {
  if (state.shareComposerDraft && !prev.shareComposerDraft) adoptCurrentDraft();
});
