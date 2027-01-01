// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";
import { formatApiErrorBody } from "@/lib/format-fastapi-error";
import { soundUrl } from "../voice/reading-sound";

export interface NaturalVoice {
  id: string;
  name: string;
  woman: boolean;
  languages: string[];
  /** Bytes still to download before it can read; 0 when it is all here. */
  missing: number;
}

export interface NaturalVoices {
  voices: NaturalVoice[];
  setup: { running: boolean; voice: string | null; done: number; total: number; error: string | null };
  /** Bytes the voices and their engine take on the disk. */
  size: number;
}

/** This voice cannot read the text: not downloaded, or not in that language. */
export class NaturalVoiceUnavailable extends Error {}

async function refusal(response: Response): Promise<Error> {
  const body: unknown = await response.json().catch(() => null);
  const words = formatApiErrorBody(body) ?? `HTTP ${response.status}`;
  return response.status === 409 ? new NaturalVoiceUnavailable(words) : new Error(words);
}

async function ask(path: string, init?: RequestInit): Promise<NaturalVoices> {
  const response = await authFetch(`/api/voice${path}`, init);
  if (!response.ok) throw await refusal(response);
  return response.json();
}

const post = (body: unknown): RequestInit => ({
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify(body),
});

export const loadNaturalVoices = () => ask("");
export const downloadNaturalVoice = (voice: string) => ask("/setup", post({ voice }));
export const stopNaturalVoiceDownload = () => ask("/setup", { method: "DELETE" });
export const removeNaturalVoices = () => ask("", { method: "DELETE" });

/** The address of the spoken text; `releaseTtsAudioUrl` lets go of it. */
export async function naturalSpeech(
  text: string,
  voice: string,
  language: string | null,
  signal?: AbortSignal,
): Promise<string> {
  const response = await authFetch("/api/voice/speak", { ...post({ text, voice, language }), signal });
  if (!response.ok) throw await refusal(response);
  return soundUrl(await response.blob());
}
