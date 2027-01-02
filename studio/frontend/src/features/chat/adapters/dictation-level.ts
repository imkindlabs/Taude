// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

type LevelListener = (level: number) => void;
type FrameListener = (rawRms: number, now: number) => void;

const levelListeners = new Set<LevelListener>();

export function subscribeDictationLevel(listener: LevelListener): () => void {
  levelListeners.add(listener);
  return () => {
    levelListeners.delete(listener);
  };
}

function publishLevel(level: number): void {
  for (const listener of levelListeners) {
    listener(level);
  }
}

// A muted microphone sends nothing but zeros, and so does a headset for its first moment.
const SOUND_WAIT_MS = 1500;

/** Returns an idempotent cleanup function. `onSound` is called once, when sound really arrives: an open
 *  microphone can be silent for a while, and nobody should be told to speak before that. */
export function startDictationLevelMeter(
  source: MediaStream,
  onFrame?: FrameListener,
  onSound?: () => void,
): () => void {
  let audioContext: AudioContext | null = null;
  let levelRaf = 0;
  let stopped = false;
  let heard = false;
  const hear = () => {
    if (heard || stopped) return;
    heard = true;
    clearTimeout(waiting);
    onSound?.();
  };
  const waiting = setTimeout(hear, SOUND_WAIT_MS);

  const stop = () => {
    if (stopped) {
      return;
    }
    stopped = true;
    clearTimeout(waiting);
    if (levelRaf) {
      cancelAnimationFrame(levelRaf);
    }
    levelRaf = 0;
    audioContext?.close().catch(() => {
      // A closing or already-closed context is harmless.
    });
    audioContext = null;
    publishLevel(0);
  };

  try {
    const Ctx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext })
        .webkitAudioContext;
    if (!Ctx) {
      hear();
      return stop;
    }
    audioContext = new Ctx();
    audioContext.resume().catch(() => {
      // Some browsers resume automatically after microphone permission.
    });
    const node = audioContext.createMediaStreamSource(source);
    const analyser = audioContext.createAnalyser();
    analyser.fftSize = 512;
    node.connect(analyser);
    const data = new Float32Array(analyser.fftSize);
    const tick = () => {
      if (stopped) {
        return;
      }
      analyser.getFloatTimeDomainData(data);
      let sum = 0;
      for (const value of data) {
        sum += value * value;
      }
      const rms = Math.sqrt(sum / data.length);
      if (rms > 0) hear();
      onFrame?.(rms, performance.now());
      // Perceptual boost so normal speech remains clearly visible.
      publishLevel(Math.min(1, rms * 3.2));
      levelRaf = requestAnimationFrame(tick);
    };
    levelRaf = requestAnimationFrame(tick);
  } catch {
    // The waveform is cosmetic; recording can continue without Web Audio.
    hear();
    stop();
  }

  return stop;
}
