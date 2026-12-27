// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectSeparator,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { Slider } from "@/components/ui/slider";
import { transcribeAudioInput, uploadAudioInput } from "@/features/audio/api";
import { audioModelLabel } from "@/features/audio/audio-workspace-utils";
import { sttEngineFor } from "@/features/chat/adapters/studio-model-dictation-adapter";
import { useAudioVoicesStore } from "@/features/audio/stores/audio-voices-store";
import { curateSystemVoices, customTtsTarget } from "@/features/chat/adapters/studio-speech-synthesis-adapter";
import { ensureSpeechModel, loadedSpeechModels, unloadSpeechModel } from "@/features/chat/voice/speech-model-loader";
import { sttContextBody } from "@/features/settings/stores/stt-context";
import { withSttVariant } from "@/features/settings/stores/stt-model-catalog";
import { type TtsEngine, useVoiceSettingsStore } from "@/features/settings/stores/voice-settings-store";
import { type TranslationKey, useT } from "@/i18n";
import { errorMessage } from "@/lib/error-message";
import { openFilePicker } from "@/lib/open-file-picker";
import { toast } from "@/lib/toast";
import { AiSpeechIcon, VoiceIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useNavigate } from "@tanstack/react-router";
import { useEffect, useRef, useState } from "react";
import type { CharacterVoice } from "../../types";
import { narrationText } from "../../voice";
import { ConnectionVoiceFields, ConnectionVoicePicker } from "./connection-voice-fields";
import { useConnectionVoices } from "./connection-voices";
import { EditorField } from "./editor-section";
import { VoicePicker, VoicePlay } from "@/components/voice-picker";
import { naturalVoiceId } from "@/features/chat/utils/natural-voice";
import { useVoicePreview, voiceClip, voiceSaying } from "@/features/chat/voice/voice-preview";
import { useNaturalVoiceGroups, useNaturalVoices } from "@/features/settings/tabs/natural-voice";
import { SpeechModelPicker } from "./speech-model-picker";

const SAME = "settings";
const ENGINES: TtsEngine[] = ["natural", "studio", "system", "custom"];
const ENGINE_LABEL: Record<TtsEngine, TranslationKey> = {
  natural: "settings.voice.readAloud.engineNatural",
  studio: "settings.voice.readAloud.engineStudio",
  system: "settings.voice.readAloud.engineSystem",
  custom: "characters.voice.connection",
};
const ENGINE_HINT: Record<string, TranslationKey> = {
  natural: "settings.voice.readAloud.naturalVoiceDescription",
  studio: "characters.voice.studioHint",
  system: "characters.voice.systemHint",
  custom: "characters.voice.customHint",
};
const AUDIO_ACCEPT = "audio/*,.wav,.mp3,.flac,.ogg,.oga,.opus,.m4a,.aac,.webm";

type VoiceEditorProps = {
  voice: CharacterVoice | null | undefined;
  name: string;
  greeting: string;
  onChange: (voice: CharacterVoice | null) => void;
};

function previewText(greeting: string, name: string): string {
  const spoken = narrationText(greeting.replace(/\{\{char\}\}/gi, name.trim()).replace(/\{\{user\}\}/gi, "you"), "dialogue");
  const cut = spoken.slice(0, 220);
  const end = Math.max(cut.lastIndexOf(". "), cut.lastIndexOf("! "), cut.lastIndexOf("? "));
  return (spoken.length > 220 && end > 60 ? cut.slice(0, end + 1) : cut).trim();
}

/** The clip's words, with the speech-to-text model from Voice settings, as the Audio page does for a reference. */
async function transcribeSample(inputId: string): Promise<string> {
  const voice = useVoiceSettingsStore.getState();
  const engine = sttEngineFor(voice.sttModel);
  const result = await transcribeAudioInput(
    { input_id: inputId },
    {
      model: withSttVariant(voice.sttModel, voice.sttGgufVariant),
      engine,
      device: voice.sttDevice,
      purpose: "reference",
      ...sttContextBody(voice.sttModel, engine, voice.sttContextLength),
    },
  );
  return result.text.trim();
}

function useSystemVoices(): SpeechSynthesisVoice[] {
  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>([]);
  useEffect(() => {
    if (typeof window === "undefined" || !window.speechSynthesis) return;
    const synth = window.speechSynthesis;
    const load = () => setVoices(synth.getVoices());
    load();
    synth.addEventListener?.("voiceschanged", load);
    return () => synth.removeEventListener?.("voiceschanged", load);
  }, []);
  return voices;
}

/** Speech models loaded right now; polled because loads and idle unloads happen elsewhere. */
function useResidentSpeechModels(enabled: boolean): [string[], () => void] {
  const [ids, setIds] = useState<string[]>([]);
  const [tick, setTick] = useState(0);
  useEffect(() => {
    if (!enabled) return;
    let live = true;
    const read = () =>
      void loadedSpeechModels()
        .then((loaded) => live && setIds(loaded))
        .catch(() => {});
    read();
    const timer = setInterval(read, 10_000);
    return () => {
      live = false;
      clearInterval(timer);
    };
  }, [enabled, tick]);
  return [ids, () => setTick((n) => n + 1)];
}

/** One character's read-aloud engine, speech model and voice; unset parts follow Settings → Voice. */
export function VoiceEditor({ voice, name, greeting, onChange }: VoiceEditorProps) {
  const t = useT();
  const settingsEngine = useVoiceSettingsStore((s) => s.ttsEngine);
  const settingsRate = useVoiceSettingsStore((s) => s.ttsRate);
  const settingsPitch = useVoiceSettingsStore((s) => s.ttsPitch);
  const settingsProviderId = useVoiceSettingsStore((s) => s.ttsProviderId);
  const settingsProviderVoice = useVoiceSettingsStore((s) => s.ttsProviderVoice);
  const settingsProviderModel = useVoiceSettingsStore((s) => s.ttsProviderModel);
  const savedVoices = useAudioVoicesStore((s) => s.voices);
  const systemVoices = useSystemVoices();
  const [uploading, setUploading] = useState(false);
  const current = voice ?? {};
  const latestVoice = useRef(current);
  latestVoice.current = current;
  const engine = current.engine ?? settingsEngine;
  const [resident, refreshResident] = useResidentSpeechModels(engine === "studio");
  const target = customTtsTarget(current, { ttsProviderId: settingsProviderId, ttsProviderModel: settingsProviderModel });
  const connectionVoices = useConnectionVoices(engine === "custom" ? target.providerId : "", target.model);
  const [naturalVoices] = useNaturalVoices(engine === "natural");
  const naturalGroups = useNaturalVoiceGroups(naturalVoices?.voices ?? []);
  const preview = useVoicePreview(refreshResident);
  const [modelBusy, setModelBusy] = useState(false);
  const navigate = useNavigate();
  const residentModel = current.studioModel
    ? resident.find((id) => id.toLowerCase() === current.studioModel?.toLowerCase())
    : resident[0];

  useEffect(() => {
    void useAudioVoicesStore.getState().refresh();
  }, []);

  const update = (patch: Partial<CharacterVoice>) => {
    // Merges into the newest voice: a sample upload finishes after edits made meanwhile.
    const next: CharacterVoice = { ...latestVoice.current, ...patch };
    for (const key of Object.keys(next) as (keyof CharacterVoice)[]) {
      if (next[key] === undefined || next[key] === "") delete next[key];
    }
    onChange(Object.keys(next).length ? next : null);
  };

  const addSample = () =>
    openFilePicker(AUDIO_ACCEPT, (files) => {
      const file = files[0];
      if (!file) return;
      setUploading(true);
      void (async () => {
        try {
          const input = await uploadAudioInput(file, file.name);
          // Some cloning models need the clip's words; without them the voice can't speak.
          const transcript = await transcribeSample(input.id).catch(() => "");
          const saved = await useAudioVoicesStore.getState().save({
            source: { input_id: input.id },
            name: name.trim() || file.name.replace(/\.[^.]+$/, ""),
            transcript: transcript || null,
          });
          update({ studioVoiceId: saved.id });
          if (transcript) toast.success(t("characters.voice.sampleSaved", { name: saved.name }));
          else toast.warning(t("characters.voice.sampleSaved", { name: saved.name }), { description: t("characters.voice.sampleNoTranscript") });
        } catch (error) {
          toast.error(t("characters.voice.sampleFailed"), { description: errorMessage(error) });
        } finally {
          setUploading(false);
        }
      })();
    });

  const text = previewText(greeting, name) || t("characters.voice.previewFallback", { name: name.trim() || "…" });
  // In the character's own words and at its own speed, for the picked voice as for the others.
  const listen = (part: Partial<CharacterVoice>) => voiceSaying(text, { ...current, engine, ...part });
  const naturalHere = (id: string) => naturalVoices?.voices.find((one) => one.id === id)?.missing === 0;
  const listenNatural = (id: string) => (naturalHere(id) ? listen({ naturalVoice: id }) : voiceClip(id));

  const studioVoiceKnown = !current.studioVoiceId || savedVoices.some((v) => v.id === current.studioVoiceId);
  const curatedSystem = curateSystemVoices(systemVoices, current.systemVoiceURI);
  const unloadResident = () => {
    if (!residentModel) return;
    setModelBusy(true);
    unloadSpeechModel(residentModel)
      .then(() => toast.success(t("characters.voice.unloaded", { name: audioModelLabel(residentModel) })))
      .catch((error) => toast.error(t("characters.voice.unloadFailed"), { description: errorMessage(error) }))
      .finally(() => {
        setModelBusy(false);
        refreshResident();
      });
  };

  const loadNow = () => {
    if (!current.studioModel) return;
    setModelBusy(true);
    ensureSpeechModel(current.studioModel, current.studioModelVariant, { automatic: false })
      .catch((error) => toast.error(t("characters.voice.loadFailed"), { description: errorMessage(error) }))
      .finally(() => {
        setModelBusy(false);
        refreshResident();
      });
  };

  // Audio keeps the mode it was left in, so name the speech task.
  const openAudio = () => void navigate({ to: "/audio", search: { task: "text-to-speech" } });


  return (
    <div className="flex flex-col gap-5">
      <EditorField label={t("characters.voice.engine")} hint={t("characters.voice.engineHint")}>
        <Select value={current.engine ?? SAME} onValueChange={(value) => update({ engine: value === SAME ? undefined : (value as TtsEngine) })}>
          <SelectTrigger size="sm" className="w-64" aria-label={t("characters.voice.engine")}>
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            <SelectItem value={SAME}>{t("characters.voice.engineSame", { engine: t(ENGINE_LABEL[settingsEngine]) })}</SelectItem>
            <SelectSeparator />
            {ENGINES.map((option) => (
              <SelectItem key={option} value={option}>
                {t(ENGINE_LABEL[option])}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </EditorField>
      {engine === "studio" ? (
        <EditorField label={t("characters.voice.model")} hint={t("characters.voice.modelHint")}>
          <div className="flex flex-wrap items-center gap-2">
            <SpeechModelPicker
              value={current.studioModel}
              residentId={residentModel}
              placeholder={t("characters.voice.modelPlaceholder")}
              onPick={(studioModel, studioModelVariant) => update({ studioModel, studioModelVariant })}
            />
            {current.studioModel ? (
              <Button type="button" variant="outline" size="sm" className="rounded-md" onClick={() => update({ studioModel: undefined, studioModelVariant: undefined })}>
                {t("characters.voice.modelClear")}
              </Button>
            ) : null}
            {residentModel ? (
              <>
                <span className="text-ui-12 text-muted-foreground">{t("characters.voice.modelLoaded")}</span>
                <Button type="button" variant="outline" size="sm" className="rounded-md" disabled={modelBusy} onClick={unloadResident}>
                  {t("characters.voice.unload")}
                </Button>
              </>
            ) : (
              <>
                <span className="text-ui-12 text-muted-foreground">{t("characters.voice.modelNotLoaded")}</span>
                {current.studioModel ? (
                  <Button type="button" variant="outline" size="sm" className="rounded-md" disabled={modelBusy} onClick={loadNow}>
                    {t("characters.voice.loadNow")}
                  </Button>
                ) : null}
              </>
            )}
            <Button type="button" variant="outline" size="sm" className="rounded-md" onClick={openAudio}>
              <HugeiconsIcon icon={AiSpeechIcon} strokeWidth={1.75} className="size-icon" />
              {t("characters.voice.openAudio")}
            </Button>
          </div>
          {current.studioModel && !residentModel ? (
            <p className="text-ui-12 text-muted-foreground">{t("characters.voice.loadsOnPlay", { name: name.trim() || "…" })}</p>
          ) : null}
        </EditorField>
      ) : null}
      {engine === "custom" ? <ConnectionVoiceFields voice={current} update={update} /> : null}
      <EditorField label={t("characters.voice.voice")} hint={t(ENGINE_HINT[engine] ?? ENGINE_HINT.system)}>
        <div className="flex flex-wrap items-center gap-2">
          {engine === "studio" ? (
            <>
              <VoicePicker
                className="w-64"
                label={t("characters.voice.voice")}
                value={current.studioVoiceId || SAME}
                groups={[
                  { voices: [{ id: SAME, name: t("characters.voice.sameAsSettings"), silent: true }] },
                  {
                    voices: [
                      ...savedVoices.map((saved) => ({ id: saved.id, name: saved.name })),
                      ...(studioVoiceKnown ? [] : [{ id: current.studioVoiceId as string, name: t("characters.voice.savedVoice") }]),
                    ],
                  },
                ]}
                onPick={(id) => update({ studioVoiceId: id === SAME ? undefined : id })}
                listen={(id) => listen({ studioVoiceId: id })}
                now={listen({})}
                preview={preview}
              />
              <Button type="button" variant="outline" size="sm" className="rounded-md" disabled={uploading} onClick={addSample}>
                <HugeiconsIcon icon={VoiceIcon} strokeWidth={1.75} className="size-icon" />
                {uploading ? t("characters.voice.sampleUploading") : t("characters.voice.addSample")}
              </Button>
            </>
          ) : engine === "natural" ? (
            <VoicePicker
              className="w-64"
              label={t("characters.voice.voice")}
              value={current.naturalVoice || SAME}
              groups={[{ voices: [{ id: SAME, name: t("characters.voice.sameAsSettings"), silent: true }] }, ...naturalGroups]}
              onPick={(id) => update({ naturalVoice: id === SAME ? undefined : id })}
              listen={listenNatural}
              now={listenNatural(current.naturalVoice || naturalVoiceId())}
              preview={preview}
            />
          ) : engine === "system" ? (
            <VoicePicker
              className="w-64"
              label={t("characters.voice.voice")}
              value={current.systemVoiceURI || SAME}
              groups={[
                { voices: [{ id: SAME, name: t("characters.voice.sameAsSettings"), silent: true }] },
                { voices: curatedSystem.map((system) => ({ id: system.voiceURI, name: system.name })) },
              ]}
              onPick={(id) => update({ systemVoiceURI: id === SAME ? undefined : id })}
              listen={(id) => listen({ systemVoiceURI: id })}
              now={listen({})}
              preview={preview}
            />
          ) : (
            <>
              <VoicePlay id="custom" name={t("characters.voice.voice")} start={listen({})} preview={preview} />
              <ConnectionVoicePicker
                key={`${target.providerId}\n${target.model}`}
                value={current.providerVoice ?? ""}
                voices={connectionVoices}
                fallback={(target.providerId === settingsProviderId && target.model === settingsProviderModel.trim() ? settingsProviderVoice.trim() : "") || "alloy"}
                onChange={(providerVoice) => update({ providerVoice })}
              />
            </>
          )}
        </div>
      </EditorField>
      {engine === "custom" ? (
        <EditorField label={t("characters.voice.style")} hint={t("characters.voice.styleHint")}>
          <Textarea
            className="min-h-16 max-w-xl"
            value={current.providerInstructions ?? ""}
            maxLength={2000}
            aria-label={t("characters.voice.style")}
            onChange={(event) => update({ providerInstructions: event.target.value })}
          />
        </EditorField>
      ) : null}
      <EditorField label={t("characters.voice.speed")} hint={t("characters.voice.speedHint")}>
        <div className="flex items-center gap-3">
          {/* Unset follows Voice settings and shows its value; any move, 1.00 included, is the character's own. */}
          <Slider
            value={[current.rate ?? settingsRate]}
            min={0.5}
            max={2}
            step={0.05}
            className="max-w-80 flex-1"
            aria-label={t("characters.voice.speed")}
            onValueChange={([value]) => update({ rate: value })}
          />
          <span className="w-12 text-ui-12 tabular-nums text-muted-foreground">{(current.rate ?? settingsRate).toFixed(2)}×</span>
          {current.rate !== undefined ? (
            <Button type="button" variant="outline" size="sm" className="rounded-md" onClick={() => update({ rate: undefined })}>
              {t("characters.voice.useSettings")}
            </Button>
          ) : null}
        </div>
      </EditorField>
      {engine === "system" ? (
        <EditorField label={t("characters.voice.pitch")}>
          <div className="flex items-center gap-3">
            <Slider
              value={[current.pitch ?? settingsPitch]}
              min={0}
              max={2}
              step={0.05}
              className="max-w-80 flex-1"
              aria-label={t("characters.voice.pitch")}
              onValueChange={([value]) => update({ pitch: value })}
            />
            <span className="w-12 text-ui-12 tabular-nums text-muted-foreground">{(current.pitch ?? settingsPitch).toFixed(2)}</span>
            {current.pitch !== undefined ? (
              <Button type="button" variant="outline" size="sm" className="rounded-md" onClick={() => update({ pitch: undefined })}>
                {t("characters.voice.useSettings")}
              </Button>
            ) : null}
          </div>
        </EditorField>
      ) : null}
    </div>
  );
}
