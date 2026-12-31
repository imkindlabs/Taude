// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useCallback, useEffect, useRef, useState } from "react";
import { StudioSpeechSynthesisAdapter } from "@/features/chat/adapters/studio-speech-synthesis-adapter";
import { useVoiceSettingsStore } from "@/features/settings/stores/voice-settings-store";
import { type SpeechVoiceOverride, registerSpeechRouter } from "./speech-routing";

/** Starts a voice and returns what stops it. `ended` is not called for a voice that was stopped. */
export type StartVoice = (told: { heard: () => void; ended: () => void }) => () => void;

/** A natural voice from its recorded sentence, which the app brings along: no download, no waiting. */
export function voiceClip(voice: string): StartVoice {
  return ({ heard, ended }) => {
    const { ttsRate, ttsVolume } = useVoiceSettingsStore.getState();
    const audio = new Audio(`/voices/${voice}.mp3`);
    audio.volume = ttsVolume;
    audio.defaultPlaybackRate = ttsRate;
    audio.playbackRate = ttsRate;
    audio.onplaying = heard;
    audio.onended = ended;
    audio.play().catch(ended);
    return () => {
      audio.onplaying = null;
      audio.onended = null;
      audio.pause();
    };
  };
}

/** Any other voice, by letting it say something. */
export function voiceSaying(text: string, voice: SpeechVoiceOverride | null): StartVoice {
  return ({ heard, ended }) => {
    const unroute = registerSpeechRouter((spoken) => (spoken === text ? { text, voice } : null));
    const utterance = new StudioSpeechSynthesisAdapter().speak(text);
    // The voice is looked up while speak() runs.
    unroute();
    const look = () => {
      if (utterance.status.type === "ended") ended();
      else if (utterance.status.type === "running") heard();
    };
    const leave = utterance.subscribe(look);
    look();
    return () => {
      leave();
      utterance.cancel();
    };
  };
}

export interface VoicePreview {
  /** The voice that is heard, or about to be. */
  id: string | null;
  waiting: boolean;
  toggle: (id: string, start: StartVoice) => void;
  stop: () => void;
}

/** One voice at a time, and none once the page is left. */
export function useVoicePreview(onEnd?: () => void): VoicePreview {
  const [now, setNow] = useState<{ id: string; waiting: boolean } | null>(null);
  const running = useRef<{ id: string; stop: () => void } | null>(null);
  const after = useRef(onEnd);
  after.current = onEnd;
  const stop = useCallback(() => {
    const last = running.current;
    running.current = null;
    last?.stop();
    setNow(null);
  }, []);
  const toggle = useCallback(
    (id: string, start: StartVoice) => {
      const again = running.current?.id === id;
      stop();
      if (again) return;
      const mine = { id, stop: () => undefined as void };
      running.current = mine;
      setNow({ id, waiting: true });
      const halt = start({
        heard: () => running.current === mine && setNow({ id, waiting: false }),
        ended: () => {
          if (running.current !== mine) return;
          running.current = null;
          setNow(null);
          after.current?.();
        },
      });
      mine.stop = halt;
    },
    [stop],
  );
  useEffect(() => stop, [stop]);
  return { id: now?.id ?? null, waiting: now?.waiting ?? false, toggle, stop };
}
