// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import * as paddedReply from "../src/lib/padded-reply.ts";
import { READING_MODULES } from "./helpers/reading-modules.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

type Voice = { name: string; lang: string; default: boolean; voiceURI: string; localService: boolean };
type Spoken = { text: string; voice?: Voice; lang?: string };
type Adapter = {
  StudioSpeechSynthesisAdapter: new () => { speak: (text: string, lang?: string) => unknown };
};

const voice = (name: string, lang: string, isDefault = false): Voice => ({
  name,
  lang,
  default: isDefault,
  voiceURI: name,
  localService: false,
});

const LINUX_CHROME_VOICES = [
  voice("Google Deutsch", "de-DE", true),
  voice("Google US English", "en-US"),
  voice("Google UK English Female", "en-GB"),
  voice("Google français", "fr-FR"),
];

async function speakWith(
  voices: Voice[],
  languages: string[],
  lang?: string,
  ttsVoiceURI = "default",
): Promise<Spoken> {
  const spoken: Spoken[] = [];
  const g = globalThis as Record<string, unknown>;
  const originalNavigator = globalThis.navigator;
  g.window = g;
  g.speechSynthesis = { getVoices: () => voices, cancel: () => {}, speak: (u: Spoken) => spoken.push(u) };
  g.SpeechSynthesisUtterance = class {
    text: string;
    constructor(text: string) {
      this.text = text;
    }
    addEventListener() {}
  };
  Object.defineProperty(globalThis, "navigator", {
    value: { language: languages[0], languages },
    configurable: true,
  });
  try {
    const adapter = loadWithStubs<Adapter>(
      new URL("../src/features/chat/adapters/studio-speech-synthesis-adapter.ts", import.meta.url),
      {
        "@/features/auth": { authFetch: async () => ({ ok: false }) },
        "../../settings/api/openai-model-catalog": {},
        "@/lib/format-fastapi-error": {},
        "@/lib/padded-reply": paddedReply,
        "../search-images/search-images": { stripSearchImageTokens: (text: string) => text },
        "../voice/speech-text": {},
        "../voice/linux-system-voice": { canProbeLinuxVoice: () => false },
        "../api/natural-voice-api": { NaturalVoiceUnavailable: class extends Error {} },
        "../utils/natural-voice": {},
        ...READING_MODULES,
        "../voice/speech-routing": { liveSpeech: () => null, routeSpeech: () => null, speechIsAutomatic: () => false },
        "../voice/read-aloud-selection": { takeReadSelection: () => null },
        "../voice/speech-model-loader": { ensureSpeechModel: async () => "", SpeechModelNotLoadedError: class extends Error {} },
        "../voice/tts-chunk-plan": {},
        "../utils/speech-text": { markdownToSpeechText: (text: string) => text },
        "../stores/external-providers-store": { useExternalProvidersStore: { getState: () => ({}) } },
        "../api/providers-api": {},
        "../external-providers": {},
        "@/features/settings/stores/voice-settings-store": {
          useVoiceSettingsStore: {
            getState: () => ({
              ttsEngine: "system",
              ttsVoiceURI,
              ttsRate: 1,
              ttsPitch: 1,
              ttsVolume: 1,
              dictationLanguage: "auto",
            }),
          },
        },
        "@/lib/toast": { toast: { error: () => {}, warning: () => {}, info: () => {} } },
        "@/features/audio/audio-workspace-constants": { TTS_MAX_TOKENS: 1000 },
      },
    );
    new adapter.StudioSpeechSynthesisAdapter().speak("The sky is blue.", lang);
    await new Promise((resolve) => setTimeout(resolve, 0));
  } finally {
    Reflect.deleteProperty(g, "window");
    Reflect.deleteProperty(g, "speechSynthesis");
    Reflect.deleteProperty(g, "SpeechSynthesisUtterance");
    Object.defineProperty(globalThis, "navigator", { value: originalNavigator, configurable: true });
  }
  assert.equal(spoken.length, 1);
  return spoken[0] as Spoken;
}

test("the default voice follows the browser language when the device default is another language", async () => {
  const u = await speakWith(LINUX_CHROME_VOICES, ["en-US", "en"]);
  assert.equal(u.voice?.name, "Google US English");
  assert.equal(u.lang, "en-US");
});

test("a later browser language is used when the first has no voice", async () => {
  const u = await speakWith(LINUX_CHROME_VOICES, ["nl-NL", "fr-FR"]);
  assert.equal(u.voice?.name, "Google français");
});

test("the device default stays when it matches the browser language", async () => {
  const voices = [voice("Google US English", "en-US"), voice("Samantha", "en-US", true)];
  assert.equal((await speakWith(voices, ["en-US"])).voice?.name, "Samantha");
});

test("the device default is used when no voice matches the browser language", async () => {
  assert.equal((await speakWith(LINUX_CHROME_VOICES, ["ja-JP"])).voice?.name, "Google Deutsch");
});

test("an explicit language and an explicit voice still win", async () => {
  assert.equal((await speakWith(LINUX_CHROME_VOICES, ["en-US"], "fr")).voice?.name, "Google français");
  assert.equal(
    (await speakWith(LINUX_CHROME_VOICES, ["en-US"], undefined, "Google UK English Female")).voice?.name,
    "Google UK English Female",
  );
});

test("browser language order decides before a secondary language keeps the device default", async () => {
  assert.equal((await speakWith(LINUX_CHROME_VOICES, ["en-US", "de-DE"])).voice?.name, "Google US English");
});

test("an explicit regional tag picks its own voice over the browser language voice", async () => {
  const voices = [
    voice("Google Deutsch", "de-DE", true),
    voice("Google 普通话（中国大陆）", "zh-CN"),
    voice("Google 粤語（香港）", "zh-HK"),
  ];
  const u = await speakWith(voices, ["zh-CN"], "zh-HK");
  assert.equal(u.voice?.name, "Google 粤語（香港）");
  assert.equal(u.lang, "zh-HK");
});
