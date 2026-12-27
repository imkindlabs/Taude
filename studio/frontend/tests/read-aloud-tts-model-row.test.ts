// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";
import { readAudioWorkspaceSource } from "./helpers/audio-workspace.ts";

const source = readSrc("features/settings/tabs/voice-tab.tsx");
const en = readSrc("i18n/locales/en.ts");
const audioSource = readAudioWorkspaceSource();

test("the studio TTS row offers the Audio page it tells the user to use", () => {
  // Settings is a modal, so it must close or Audio opens behind it.
  assert.match(
    source,
    /label=\{t\("settings\.voice\.readAloud\.modelLabel"\)\}[\s\S]*?useSettingsDialogStore\.getState\(\)\.closeDialog\(\);[\s\S]{0,200}?void navigate\(\{\s*to: "\/audio",/,
  );
  assert.match(source, /t\("settings\.voice\.readAloud\.openAudioAction"\)/);
  assert.match(en, /openAudioAction: "Open Audio",/);
});

test("the row lands on the TTS selector, not the mode Audio was left in", () => {
  // AudioPage stays mounted and keeps its `mode`, so plain /audio can show the wrong selector.
  assert.match(
    source,
    /to: "\/audio",\s*search: \{ task: "text-to-speech" \},/,
  );
  // Audio ignored a task without a model, so the task names the page via the busy gate.
  assert.match(
    audioSource,
    /const urlWorkflow = audioRouteIntent\(routeSearch\);[\s\S]*?audioWorkflowUrlAction\(\{\s*urlWorkflow,/,
  );
  // Refused switch keeps the parameter so the retry rides busy dep; a success drops the task.
  assert.match(
    audioSource,
    /if \(!transitionWorkflow\(action\.workflow\)\) return;\s*lastSyncedWorkflow\.current = action\.workflow;[\s\S]{0,120}?void navigateSelf\(\{\s*to: "\/audio",\s*search: \{ workflow: action\.workflow \},\s*replace: true,\s*\}\);/,
  );
  assert.match(audioSource, /\}, \[\s*active,\s*busy,/);
});

test("custom TTS explains the strict voice default", () => {
  assert.match(
    en,
    /customVoiceDescription: "Voice name the endpoint expects; defaults to alloy",/,
  );
  assert.doesNotMatch(en, /customVoiceDescription: .*optional/i);
});

test("a voice that has to be made first shows the wait on its own button", () => {
  const preview = readSrc("features/chat/voice/voice-preview.ts");
  assert.match(preview, /setNow\(\{ id, waiting: true \}\);/);
  assert.match(preview, /heard: \(\) => running\.current === mine && setNow\(\{ id, waiting: false \}\),/);
  const picker = readSrc("components/voice-picker.tsx");
  // Waiting outranks playing: the voice is on during both.
  assert.match(picker, /\{on && preview\.waiting \? \(\s*<Spinner[\s\S]*?\) : on \? \(/);
});
