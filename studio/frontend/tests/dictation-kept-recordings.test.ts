// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test, { mock } from "node:test";

import * as outcome from "../src/features/chat/adapters/dictation-outcome.ts";
import * as progress from "../src/features/chat/adapters/dictation-progress.ts";
import { sttVocabularyHeader } from "../src/features/settings/stores/stt-vocabulary.ts";
import type { StudioDictationSession } from "../src/features/chat/adapters/studio-web-speech-dictation-adapter.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

type ToastOptions = {
  action?: { onClick: () => void };
  onDismiss?: () => void;
};
const toasts: { message: string; options?: ToastOptions }[] = [];
const uploads: { size: number; vocabulary: string | undefined; live: boolean }[] = [];
let transcribe: (n: number) => Response = () => reply("hello");
let load = () => new Response("{}");
let onFrame: (rms: number, now: number) => void;
let openMicrophone: () => Promise<unknown>;
let unplug: () => void;
let released = 0;
let soundArrives = true;

const reply = (text: string) => new Response(JSON.stringify({ text }));
const refuse = (detail: string) =>
  new Response(JSON.stringify({ detail }), { status: 500 });
const microphone = async () => ({
  getTracks: () => [{ stop: () => released++ }],
});

class FakeRecorder extends EventTarget {
  state = "inactive";
  mimeType = "audio/webm";
  start() {
    this.state = "recording";
  }
  stop() {
    this.state = "inactive";
    const data = new Blob(["audio"]);
    this.dispatchEvent(Object.assign(new Event("dataavailable"), { data }));
    this.dispatchEvent(new Event("stop"));
  }
}

for (const [name, value] of Object.entries({
  window: { isSecureContext: true },
  MediaRecorder: { isTypeSupported: () => true },
  navigator: { mediaDevices: { getUserMedia: () => openMicrophone() } },
}))
  Object.defineProperty(globalThis, name, { value, configurable: true });

const show = (message: string, options?: ToastOptions) =>
  toasts.push({ message, options });

const stubs: Record<string, unknown> = {
  "@/lib/format-fastapi-error": {
    formatApiErrorBody: (body: { detail?: string }) => body.detail,
  },
  "@/lib/model-lifecycle-events": {
    notifyModelLifecycle() {},
    withModelLoadNotice: (_k: string, _m: string, run: () => unknown) => run(),
  },
  "../../audio/audio-cpp-catalog": { isAudioCppFolderId: () => false },
  "@/features/auth": {
    authFetch: async (url: string, { body, headers }: Record<string, never>) => {
      if (url.includes("/stt/load")) return load();
      uploads.push({
        size: (body as Blob).size,
        vocabulary: headers["X-Unsloth-Vocabulary"],
        live: url.includes("live=true"),
      });
      return transcribe(uploads.length);
    },
  },
  "@/features/settings/stores/voice-settings-store": {
    AUDIO_CPP_STT_MODELS: new Set(),
    MTMD_STT_MODELS: new Set(["qwen3-asr-0.6b"]),
    applyDictationDictionary: (text: string) => text,
    isCuratedSttModel: () => true,
    isModelDictationLanguage: () => true,
    recordRecentDictation() {},
    resolveModelDictationLanguage: () => "en",
    sttContextBody: () => ({}),
    sttModelVariant: () => null,
    sttVocabularyHeader,
    useVoiceSettingsStore: {
      getState: () => ({ sttModel: "qwen3-asr-0.6b", dictionary: ["Unsloth"] }),
    },
  },
  "@/i18n": { translate: (key: string) => key.split(".").at(-1) },
  sonner: { toast: { error: show, info: show, warning: show, dismiss() {} } },
  "./dictation-level": {
    startDictationLevelMeter: (_stream: unknown, frame: typeof onFrame, onSound: () => void) => {
      onFrame = frame;
      if (soundArrives) onSound();
      return () => {};
    },
  },
  "./dictation-outcome": outcome,
  "./dictation-progress": progress,
  "./pcm-recorder": { createAudioRecorder: () => new FakeRecorder() },
  "./stt-errors": {
    SttModelNotDownloadedError: class extends Error {},
    sttRequestError: (_status: number, detail: string) => new Error(detail),
  },
};

const loadAdapter = <T>(name: string) =>
  loadWithStubs<T>(
    new URL(`../src/features/chat/adapters/${name}.ts`, import.meta.url),
    new Proxy(stubs, { has: () => true, get: (all, id: string) => all[id] ?? {} }),
  );
stubs["./studio-web-speech-dictation-adapter"] = {
  ...loadAdapter<object>("studio-web-speech-dictation-adapter"),
  describeMediaError: (error: Error) => error.name,
  onMicrophoneLost: (_stream: unknown, listener: () => void) => {
    unplug = listener;
  },
  resolveDictationChatId: () => "chat-1",
};
const { StudioModelDictationAdapter } = loadAdapter<
  typeof import("../src/features/chat/adapters/studio-model-dictation-adapter.ts")
>("studio-model-dictation-adapter");

const flush = async () => {
  for (let i = 0; i < 12; i += 1)
    await new Promise((resolve) => setImmediate(resolve));
};

async function record(chatId?: null) {
  const session = new StudioModelDictationAdapter({
    chatId,
  }).listen() as Required<StudioDictationSession>;
  const spoken: string[] = [];
  session.onSpeech(({ transcript }) => spoken.push(transcript));
  await flush();
  return { session, spoken };
}

test.beforeEach(() => {
  toasts.length = 0;
  uploads.length = 0;
  released = 0;
  soundArrives = true;
  transcribe = () => reply("hello");
  load = () => new Response("{}");
  openMicrophone = microphone;
});

for (const chatId of [undefined, null]) {
  test(`a failed recording is retried from the ${chatId === null ? "toast" : "bar"} with the same audio`, async () => {
    transcribe = (n) => (n === 1 ? refuse("server gone") : reply("hello"));
    const { session, spoken } = await record(chatId);
    void session.stop();
    await flush();
    assert.equal(session.progress.get().phase, "failed");
    assert.equal(outcome.dictationFailed(), true);
    assert.deepEqual(spoken, []);
    if (chatId === null) {
      const { options } = toasts.at(-1) ?? {};
      // Sonner is still removing the clicked toast, so a reused id would vanish with it.
      assert.equal(options && "id" in options, false);
      options?.action?.onClick();
      options?.onDismiss?.();
    } else session.retry();
    await flush();
    assert.deepEqual(spoken, ["hello"]);
    assert.equal(uploads[0].size, uploads[1].size);
    assert.equal(outcome.dictationFailed(), false);
  });
}

test("discarding a failure keeps the part that was transcribed", async () => {
  transcribe = (n) => (n === 1 ? reply("first part") : refuse("server gone"));
  const { session, spoken } = await record();
  onFrame(0.2, performance.now());
  onFrame(0.2, performance.now() + 60_000);
  await flush();
  void session.stop();
  await flush();
  session.cancel();
  assert.deepEqual(spoken, ["first part"]);
  assert.equal(session.status.type, "ended");
});

for (const [name, message, interrupt] of [
  ["an unplugged microphone", "micDisconnected", () => unplug()],
  [
    "a microphone refused on return",
    "NotAllowedError",
    async (session: Required<StudioDictationSession>) => {
      session.pause();
      await flush();
      openMicrophone = () =>
        Promise.reject(new DOMException("no", "NotAllowedError"));
      session.resume();
    },
  ],
  ["a model that will not load", "out of memory", null],
] as const) {
  test(`${name} ends the recording but keeps what was said`, async () => {
    if (!interrupt) load = () => refuse(message);
    const { session, spoken } = await record();
    await interrupt?.(session);
    await flush();
    assert.deepEqual(spoken, ["hello"]);
    assert.equal(session.status.type, "ended");
    assert.equal(progress.dictationRecording(), false);
    assert.equal(toasts.map((toast) => toast.message).join(), message);
  });
}

test("silence says so, and custom spellings reach the model", async () => {
  transcribe = () => reply("");
  const { session, spoken } = await record();
  await session.stop();
  assert.deepEqual(spoken, []);
  assert.equal(toasts[0].message, "noSpeech");
  assert.equal(uploads[0].vocabulary, "Unsloth");
});

test("a pause releases the microphone, and resuming adds to what was said", async () => {
  transcribe = (n) => reply(n === 1 ? "before" : "after");
  const { session, spoken } = await record();
  session.pause();
  await flush();
  assert.equal(released, 1);
  assert.equal(progress.dictationRecording(), false);
  // It can be read and corrected during the pause.
  assert.deepEqual(spoken, ["before"]);
  session.resume();
  await flush();
  assert.equal(progress.dictationRecording(), true);
  await session.stop();
  assert.deepEqual(spoken, ["before", "after"]);
});

test("the recording says it is starting until sound really arrives", async () => {
  soundArrives = false;
  const { session } = await record();
  assert.equal(session.status.type, "running");
  assert.equal(progress.dictationStarting(session.progress.get()), true);
  session.progress.start();
  assert.equal(progress.dictationStarting(session.progress.get()), false);
  session.cancel();
});

/** Lets the next look at the open recording happen. */
const hearAgain = async () => {
  mock.timers.tick(5_000);
  await flush();
};

test("words show while somebody is still speaking, and join the message at a pause", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    transcribe = (n) => reply(["one", "one two", "One, two."][n - 1] ?? "three");
    const { session, spoken } = await record();
    const now = performance.now();
    onFrame(0.2, now);
    await hearAgain();
    assert.equal(session.progress.get().words, "one");
    // Nothing new was said, so the model is left alone.
    await hearAgain();
    assert.equal(uploads.length, 1);
    onFrame(0.2, performance.now() + 1);
    await hearAgain();
    assert.equal(session.progress.get().words, "one two");
    assert.deepEqual(spoken, []);
    assert.deepEqual(uploads.map((upload) => upload.live), [true, true]);
    onFrame(0.2, now + 9_000);
    onFrame(0, now + 9_100);
    onFrame(0, now + 9_900);
    await flush();
    assert.deepEqual(spoken, ["One, two."]);
    assert.equal(uploads[2].live, false);
    assert.equal(session.progress.get().words, "");
    onFrame(0.2, performance.now() + 1);
    await session.stop();
    assert.deepEqual(spoken, ["One, two.", "three"]);
  } finally {
    mock.timers.reset();
  }
});

test("live words that are complete already are not transcribed a second time", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  let clock = 1_000;
  const time = mock.method(performance, "now", () => clock);
  try {
    const sound = (rms: number, step = 500) => {
      clock += step;
      onFrame(rms, clock);
    };
    for (const [since, requests] of [
      [() => sound(0.001), 1],
      // Somebody mumbled.
      [() => sound(0.004), 2],
      // The window was hidden, so nobody knows what was said.
      [() => sound(0.001, 1_400), 2],
      [() => (clock += 30_000), 2],
    ] as const) {
      uploads.length = 0;
      const { session, spoken } = await record();
      sound(0.2);
      // The last word is a second old when it is heard.
      sound(0.001);
      sound(0.001);
      await hearAgain();
      assert.equal(uploads.length, 1);
      since();
      await session.stop();
      assert.equal(uploads.length, requests);
      assert.deepEqual(spoken, ["hello"]);
    }
  } finally {
    time.mock.restore();
    mock.timers.reset();
  }
});

test("a live look that fails costs nothing of the recording", async () => {
  mock.timers.enable({ apis: ["setTimeout"] });
  try {
    transcribe = (n) => (n === 1 ? refuse("busy") : reply("hello"));
    const { session, spoken } = await record();
    onFrame(0.2, performance.now());
    await hearAgain();
    assert.equal(session.progress.get().phase, "recording");
    assert.deepEqual(toasts, []);
    await session.stop();
    assert.deepEqual(spoken, ["hello"]);
  } finally {
    mock.timers.reset();
  }
});

test("a microphone granted after the user left is let go", async () => {
  let grant: (stream: unknown) => void = () => {};
  openMicrophone = () =>
    new Promise((resolve) => {
      grant = resolve;
    });
  const { session } = await record();
  session.pause();
  grant(await microphone());
  await flush();
  assert.equal(released, 1);
  assert.equal(session.progress.get().startedAt, null);
  session.cancel();
});
