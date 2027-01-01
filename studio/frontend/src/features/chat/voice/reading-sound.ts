// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Pieces of speech that are recordings, and how loud they are. */

import type { Loudness, Playing, ReadyPiece } from "./reading-session.ts";

const files = new Map<string, Blob>();

/** An address to play `sound` from. Its bytes stay at hand: the page's rules don't let it fetch its own addresses. */
export function soundUrl(sound: Blob): string {
  const url = URL.createObjectURL(sound);
  files.set(url, sound);
  return url;
}

export function releaseSoundUrl(url: string): void {
  files.delete(url);
  if (url.startsWith("blob:")) URL.revokeObjectURL(url);
}

async function bytesOf(url: string): Promise<ArrayBuffer | null> {
  const file = files.get(url);
  if (file) return file.arrayBuffer();
  const packed = /^data:[^,]*;base64,/.exec(url);
  if (!packed) return null;
  return Uint8Array.from(atob(url.slice(packed[0].length)), (letter) => letter.charCodeAt(0)).buffer;
}

/** Twenty values a second are more than a line of this width can show. */
const PER_SECOND = 20;
const RATE = 16_000;

export function loudnessOf(samples: Float32Array, rate: number): number[] {
  const step = Math.max(1, Math.floor(rate / PER_SECOND));
  const wave: number[] = [];
  for (let from = 0; from < samples.length; from += step) {
    const to = Math.min(samples.length, from + step);
    let sum = 0;
    for (let i = from; i < to; i++) sum += samples[i] * samples[i];
    // Speech stays well below the loudest a recording can hold.
    wave.push(Math.min(1, (Math.sqrt(sum / (to - from)) * 5) ** 0.8));
  }
  return wave;
}

async function measured(url: string): Promise<{ seconds: number; wave: Loudness } | null> {
  if (typeof OfflineAudioContext === "undefined") return null;
  try {
    const bytes = await bytesOf(url);
    if (!bytes) return null;
    const sound = await new OfflineAudioContext(1, 1, RATE).decodeAudioData(bytes);
    return { seconds: sound.duration, wave: loudnessOf(sound.getChannelData(0), sound.sampleRate) };
  } catch {
    // It can still be played, only not drawn.
    return null;
  }
}

/** `url` belongs to the piece from here on. */
export async function soundPiece(url: string): Promise<ReadyPiece> {
  const known = await measured(url);
  return {
    seconds: known?.seconds ?? null,
    wave: known?.wave ?? null,
    release: () => releaseSoundUrl(url),
    start: ({ from, rate, volume }, { ended, failed }): Playing => {
      const audio = new Audio(url);
      let speed = rate;
      audio.playbackRate = speed;
      audio.volume = volume;
      // Some browsers go back to the normal speed when the sound is loaded, and only then know where `from` is.
      audio.addEventListener("loadedmetadata", () => {
        audio.playbackRate = speed;
        if (from > 0) audio.currentTime = from;
      });
      audio.addEventListener("ended", ended);
      audio.addEventListener("error", () => failed(new Error("Audio playback failed.")));
      const play = () => {
        audio.play().catch((error: unknown) => {
          // Paused before it got going is no failure.
          if (!(error instanceof DOMException && error.name === "AbortError")) failed(error);
        });
      };
      play();
      return {
        at: () => audio.currentTime || from,
        pause: () => audio.pause(),
        resume: play,
        setRate: (next) => {
          speed = next;
          audio.playbackRate = next;
        },
        stop: () => {
          audio.pause();
          audio.removeAttribute("src");
        },
      };
    },
  };
}
