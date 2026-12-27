// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { formatBytes } from "@/features/hub/lib/format";
import { useVoiceSettingsStore } from "@/features/settings/stores/voice-settings-store";
import { getLocale, translate } from "@/i18n";
import { toast } from "@/lib/toast";
import {
  downloadNaturalVoice,
  loadNaturalVoices,
  type NaturalVoices,
  naturalSpeech,
} from "../api/natural-voice-api";
import { spokenLanguage } from "./spoken-language";

/** The picked voice; until there is one, the most natural for the language Bleep is used in. */
export function naturalVoiceId(): string {
  return useVoiceSettingsStore.getState().naturalVoice || (getLocale().startsWith("en") ? "alba" : "f1");
}

/** What reads the pieces of one text: its language is looked up once, from all of it. */
export function naturalReader(text: string, lang?: string, voice: string = naturalVoiceId()) {
  const language = lang ?? spokenLanguage(text) ?? getLocale();
  return (chunk: string, signal?: AbortSignal) => naturalSpeech(chunk, voice, language, signal);
}

/** Looks at the download until it has ended. */
export async function untilDownloaded(seen: (voices: NaturalVoices) => void, signal?: AbortSignal): Promise<void> {
  while (!signal?.aborted) {
    const voices = await loadNaturalVoices().catch(() => null);
    if (signal?.aborted) return;
    if (voices) seen(voices);
    if (voices && !voices.setup.running) return;
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }
}

async function download(voice: string): Promise<void> {
  try {
    await downloadNaturalVoice(voice);
    let last: NaturalVoices | null = null;
    await untilDownloaded((voices) => {
      last = voices;
    });
    const end = last as NaturalVoices | null;
    if (end?.setup.error) throw new Error(end.setup.error);
    if (end?.voices.find((one) => one.id === voice)?.missing === 0) {
      toast.success(translate("settings.voice.readAloud.naturalReady"));
    }
  } catch (error) {
    toast.error(translate("settings.voice.readAloud.naturalFailed"), {
      description: error instanceof Error ? error.message : undefined,
    });
  }
}

let offered = false;

/** Asked while the computer's plain voice is already reading: once, and never again after "Not now". */
export async function offerNaturalVoice(): Promise<void> {
  const settings = useVoiceSettingsStore.getState();
  if (offered || settings.naturalVoiceDeclined) return;
  offered = true;
  const voices = await loadNaturalVoices().catch(() => null);
  const voice = voices?.voices.find((one) => one.id === naturalVoiceId());
  if (!voices || !voice || voice.missing === 0 || voices.setup.running) return;
  toast(translate("settings.voice.readAloud.naturalOffer"), {
    description: translate("settings.voice.readAloud.naturalOnce", { size: formatBytes(voice.missing) }),
    duration: 20_000,
    className: "toast-action-pair",
    action: { label: translate("settings.voice.readAloud.naturalDownload"), onClick: () => void download(voice.id) },
    cancel: {
      label: translate("settings.voice.readAloud.naturalNotNow"),
      onClick: () => useVoiceSettingsStore.getState().declineNaturalVoice(),
    },
  });
}
