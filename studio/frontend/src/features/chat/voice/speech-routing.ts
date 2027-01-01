// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { LiveText } from "./reading-session";

/** Per-message voice for read aloud; unset fields fall back to Settings → Voice. */
export interface SpeechVoiceOverride {
  engine?: "natural" | "system" | "studio" | "custom";
  studioModel?: string;
  studioModelVariant?: string;
  studioVoiceId?: string;
  /** A speaker the speech model brings along; empty for its own default. */
  studioBuiltinVoice?: string;
  naturalVoice?: string;
  systemVoiceURI?: string;
  providerVoice?: string;
  providerId?: string;
  providerModel?: string;
  providerInstructions?: string;
  rate?: number;
  pitch?: number;
}

export interface RoutedSpeech {
  text: string;
  voice: SpeechVoiceOverride | null;
}

type SpeechRouter = (text: string) => RoutedSpeech | null;

const routers = new Set<SpeechRouter>();

/** Lets read aloud pick the speaker's voice: the speech adapter only gets the message text. */
export function registerSpeechRouter(router: SpeechRouter): () => void {
  routers.add(router);
  return () => {
    routers.delete(router);
  };
}

/** The first router that recognises the text decides its voice and what is spoken. */
export function routeSpeech(text: string): RoutedSpeech | null {
  for (const router of routers) {
    const routed = router(text);
    if (routed) return routed;
  }
  return null;
}

let automatic = false;
let growing: LiveText | null = null;

/** Auto read may not load a model; speak() is called synchronously, so the flag covers that call.
 *  `live` is the answer when it is still being written: speak() itself only gets what is there so far. */
export function speakAutomatically(speak: () => void, live: LiveText | null = null): void {
  automatic = true;
  growing = live;
  try {
    speak();
  } finally {
    automatic = false;
    growing = null;
  }
}

export function liveSpeech(): LiveText | null {
  return growing;
}

export function speechIsAutomatic(): boolean {
  return automatic;
}

// Chats that read each finished reply aloud even with the global Read replies aloud off.
const autoReadThreads = new Set<string>();

export function setThreadAutoRead(threadId: string): () => void {
  autoReadThreads.add(threadId);
  return () => {
    autoReadThreads.delete(threadId);
  };
}

export function threadAutoReads(...threadIds: (string | null | undefined)[]): boolean {
  return threadIds.some((id) => Boolean(id && autoReadThreads.has(id)));
}
