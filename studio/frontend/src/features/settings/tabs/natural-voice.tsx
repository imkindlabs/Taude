// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { type ReactElement, type ReactNode, useCallback, useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { Progress } from "@/components/ui/progress";
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectLabel,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import {
  downloadNaturalVoice,
  loadNaturalVoices,
  type NaturalVoice,
  type NaturalVoices,
  removeNaturalVoices,
  stopNaturalVoiceDownload,
} from "@/features/chat/api/natural-voice-api";
import { naturalVoiceId, untilDownloaded } from "@/features/chat/utils/natural-voice";
import { formatBytes } from "@/features/hub/lib/format";
import { useLocale, useT } from "@/i18n";
import { toast } from "@/lib/toast";
import { SettingsRow } from "../components/settings-row";
import { useVoiceSettingsStore } from "../stores/voice-settings-store";

export function useNaturalVoices(wanted: boolean): [NaturalVoices | null, (next: Promise<NaturalVoices>) => Promise<void>] {
  const [voices, setVoices] = useState<NaturalVoices | null>(null);
  const running = voices?.setup.running ?? false;
  useEffect(() => {
    if (!wanted) return;
    const gone = new AbortController();
    // Also follows a download that another window, or an earlier visit, started.
    if (running) void untilDownloaded(setVoices, gone.signal);
    else void loadNaturalVoices().then((next) => gone.signal.aborted || setVoices(next), () => undefined);
    return () => gone.abort();
  }, [wanted, running]);
  const change = useCallback(async (next: Promise<NaturalVoices>) => {
    try {
      setVoices(await next);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : String(error));
    }
  }, []);
  return [voices, change];
}

/** The voices by what they speak: the most natural ones know English only. */
export function NaturalVoiceItems({ voices }: { voices: readonly NaturalVoice[] }): ReactNode {
  const t = useT();
  const locale = useLocale();
  const english = new Intl.DisplayNames([locale], { type: "language" }).of("en");
  const groups = [voices.filter((one) => one.languages.length === 1), voices.filter((one) => one.languages.length > 1)];
  return groups.map((group) =>
    group[0] ? (
      <SelectGroup key={group[0].languages.length}>
        <SelectLabel>
          {group[0].languages.length === 1
            ? english
            : t("settings.voice.readAloud.naturalLanguages", { count: group[0].languages.length })}
        </SelectLabel>
        {group.map((one) => (
          <SelectItem key={one.id} value={one.id}>
            {one.name}
            <span className="text-muted-foreground">
              {t(one.woman ? "settings.voice.readAloud.naturalWoman" : "settings.voice.readAloud.naturalMan")}
            </span>
          </SelectItem>
        ))}
      </SelectGroup>
    ) : null,
  );
}

/** Which natural voice reads, and its one download. */
export function NaturalVoiceRows(): ReactElement {
  const t = useT();
  const [voices, change] = useNaturalVoices(true);
  useVoiceSettingsStore((state) => state.naturalVoice);
  const setPicked = useVoiceSettingsStore((state) => state.setNaturalVoice);
  const picked = naturalVoiceId();
  const voice = voices?.voices.find((one) => one.id === picked);
  const setup = voices?.setup;

  let state: ReactNode = null;
  if (voices && setup?.running) {
    const share = setup.total > 0 ? (setup.done / setup.total) * 100 : 0;
    state = (
      <SettingsRow
        label={t("settings.voice.readAloud.naturalDownloading")}
        description={t("settings.voice.readAloud.naturalProgress", { done: formatBytes(setup.done), total: formatBytes(setup.total) })}
      >
        <div className="flex items-center gap-3">
          <Progress value={share} className="w-32" aria-label={t("settings.voice.readAloud.naturalDownloading")} />
          <Button variant="outline" size="sm" onClick={() => void change(stopNaturalVoiceDownload())}>
            {t("settings.voice.readAloud.stopAction")}
          </Button>
        </div>
      </SettingsRow>
    );
  } else if (voice && voice.missing > 0) {
    state = (
      <SettingsRow
        label={t("settings.voice.readAloud.naturalMissing", { name: voice.name })}
        description={
          setup?.error && setup.voice === voice.id
            ? `${t("settings.voice.readAloud.naturalFailed")}: ${setup.error}`
            : t("settings.voice.readAloud.naturalOnce", { size: formatBytes(voice.missing) })
        }
      >
        <Button size="sm" onClick={() => void change(downloadNaturalVoice(voice.id))}>
          {t("settings.voice.readAloud.naturalDownload")}
        </Button>
      </SettingsRow>
    );
  } else if (voices && voice) {
    state = (
      <SettingsRow
        label={t("settings.voice.readAloud.naturalHere")}
        description={t("settings.voice.readAloud.naturalSize", { size: formatBytes(voices.size) })}
      >
        <Button variant="outline" size="sm" onClick={() => void change(removeNaturalVoices())}>
          {t("settings.voice.readAloud.naturalRemove")}
        </Button>
      </SettingsRow>
    );
  }

  return (
    <>
      <SettingsRow
        label={t("settings.voice.readAloud.voiceLabel")}
        description={t("settings.voice.readAloud.naturalVoiceDescription")}
      >
        <Select value={picked} onValueChange={setPicked} disabled={!voices}>
          <SelectTrigger aria-label={t("settings.voice.readAloud.voiceLabel")} className="min-w-56 max-w-72" size="sm">
            <SelectValue />
          </SelectTrigger>
          <SelectContent className="max-h-[min(--spacing(72),var(--radix-select-content-available-height))]">
            <NaturalVoiceItems voices={voices?.voices ?? []} />
          </SelectContent>
        </Select>
      </SettingsRow>
      {state}
    </>
  );
}
