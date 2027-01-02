// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { VoicePicker, VoicePlay } from "@/components/voice-picker";
import { connectionSpeechModels, isDirectOpenAISpeechProvider } from "@/features/audio/speak-connection-models";
import {
  speechModelOptions,
  useConnectionVoices,
  useSpeechCatalog,
} from "@/features/characters/components/editor/connection-voices";
import { type ExternalProviderConfig, onlySpeaks } from "@/features/chat";
import { type VoicePreview, voiceSaying } from "@/features/chat/voice/voice-preview";
import { useT } from "@/i18n";
import { type ReactElement, useState } from "react";
import { SettingsRow } from "../components/settings-row";
import { useSettingsDialogStore } from "../stores/settings-dialog-store";
import { useVoiceSettingsStore } from "../stores/voice-settings-store";

const OTHER = "\0other";
/** What is asked for where nobody chose a voice. */
const USUAL = "alloy";

/** Reading aloud with a model provider: which one, its model and its voice. */
export function ConnectionVoiceRows({ connections, sample, preview }: {
  connections: readonly ExternalProviderConfig[];
  sample: string;
  preview: VoicePreview;
}): ReactElement {
  const t = useT();
  const providerId = useVoiceSettingsStore((s) => s.ttsProviderId);
  const setProviderId = useVoiceSettingsStore((s) => s.setTtsProviderId);
  const model = useVoiceSettingsStore((s) => s.ttsProviderModel);
  const setModel = useVoiceSettingsStore((s) => s.setTtsProviderModel);
  const voice = useVoiceSettingsStore((s) => s.ttsProviderVoice);
  const setVoice = useVoiceSettingsStore((s) => s.setTtsProviderVoice);
  // What is typed in place of picking a voice from the list; null while the list shows.
  const [typed, setTyped] = useState<string | null>(null);
  const connection = connections.find((one) => one.id === providerId);
  const catalog = useSpeechCatalog(connection);
  const speaksOnly = connection !== undefined && onlySpeaks(connection);
  const models =
    connection && (speaksOnly || isDirectOpenAISpeechProvider(connection))
      ? speechModelOptions(connection, model, catalog)
      : [];
  const voices = useConnectionVoices(connection?.id ?? "", model.trim());
  const choose = (id: string) => {
    const next = connections.find((one) => one.id === id);
    setProviderId(id);
    // A model and a voice belong to the provider they were selected for.
    setModel(next ? (connectionSpeechModels(next)[0]?.id ?? "") : "");
    setVoice("");
    setTyped(null);
  };
  const chosen = voice.trim();
  const listed = voices.some((one) => one.id === chosen);
  return (
    <>
      <SettingsRow label={t("settings.voice.readAloud.connectionLabel")}>
        <div className="flex items-center gap-2">
          {connections.length > 0 ? (
            <Select value={connection?.id ?? ""} onValueChange={choose}>
              <SelectTrigger
                aria-label={t("settings.voice.readAloud.connectionLabel")}
                className="min-w-40 max-w-56"
                size="sm"
              >
                <SelectValue placeholder={t("settings.voice.readAloud.connectionPlaceholder")} />
              </SelectTrigger>
              <SelectContent>
                {connections.map((one) => (
                  <SelectItem key={one.id} value={one.id}>
                    {one.name}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          ) : null}
          <Button
            variant="outline"
            size="sm"
            onClick={() => useSettingsDialogStore.getState().openDialog("connections")}
          >
            {t("composerModelPicker.empty.addConnection")}
          </Button>
        </div>
      </SettingsRow>
      <SettingsRow label={t("settings.voice.readAloud.customModelLabel")}>
        {models.length > 0 ? (
          <Select
            value={model}
            onValueChange={(next) => {
              setModel(next);
              // OpenAI's voices differ from model to model.
              if (!speaksOnly) setVoice("");
            }}
          >
            <SelectTrigger
              aria-label={t("settings.voice.readAloud.customModelLabel")}
              className="min-w-56 max-w-72"
              size="sm"
            >
              <SelectValue placeholder={t("characters.voice.modelPlaceholder")} />
            </SelectTrigger>
            <SelectContent>
              {models.map((one) => (
                <SelectItem key={one} value={one}>
                  {one}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        ) : (
          <Input
            value={model}
            onChange={(event) => setModel(event.target.value)}
            placeholder="kokoro"
            className="h-8 w-56 max-w-72"
            aria-label={t("settings.voice.readAloud.customModelLabel")}
          />
        )}
      </SettingsRow>
      {voices.length > 0 && typed === null ? (
        <SettingsRow label={t("settings.voice.readAloud.voiceLabel")}>
          <VoicePicker
            label={t("settings.voice.readAloud.voiceLabel")}
            value={chosen}
            groups={[
              {
                voices: [
                  {
                    id: "",
                    name: speaksOnly
                      ? t("settings.voice.readAloud.studioVoiceDefault")
                      : t("characters.voice.voiceDefault", { name: USUAL }),
                  },
                  ...voices,
                  ...(chosen && !listed ? [{ id: chosen, name: chosen }] : []),
                  {
                    id: OTHER,
                    name: t(speaksOnly ? "settings.voice.readAloud.voiceById" : "characters.voice.voiceOther"),
                    silent: true,
                  },
                ],
              },
            ]}
            onPick={(id) => (id === OTHER ? setTyped("") : setVoice(id))}
            listen={(id) => voiceSaying(sample, { engine: "custom", providerVoice: id || USUAL })}
            preview={preview}
          />
        </SettingsRow>
      ) : (
        <SettingsRow
          label={t("settings.voice.readAloud.voiceLabel")}
          description={speaksOnly ? undefined : t("settings.voice.readAloud.customVoiceDescription")}
        >
          <div className="flex items-center gap-1">
            <VoicePlay
              id="custom"
              name={chosen || USUAL}
              start={voiceSaying(sample, { engine: "custom", ...(typed?.trim() ? { providerVoice: typed.trim() } : {}) })}
              preview={preview}
            />
            <Input
              value={typed ?? voice}
              autoFocus={typed !== null}
              onChange={(event) => (typed === null ? setVoice : setTyped)(event.target.value)}
              onBlur={() => {
                if (typed?.trim()) setVoice(typed.trim());
                setTyped(null);
              }}
              placeholder={speaksOnly ? t("settings.voice.readAloud.voiceById") : USUAL}
              className="h-8 w-56 max-w-72"
              aria-label={t("settings.voice.readAloud.voiceLabel")}
            />
          </div>
        </SettingsRow>
      )}
    </>
  );
}
