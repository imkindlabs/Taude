// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test, { after } from "node:test";
import { connectionSpeechModels } from "../src/features/audio/speak-connection-models.ts";
import { installLocalStorageFake } from "./helpers/kit.ts";
import { createSsrServer } from "./helpers/vite-ssr.ts";

installLocalStorageFake();
Object.assign(window.location, { href: "http://localhost/" });
const vite = await createSsrServer();
after(() => vite.close());

test("Fish Audio speaks and is never offered for a chat", async () => {
  const providers = await vite.ssrLoadModule("/src/features/chat/external-providers.ts");
  const fish = { providerType: "fish_audio" };
  assert.ok(providers.onlySpeaks(fish));
  assert.ok(providers.servesMediaRequests(fish));
  assert.equal(providers.answersChats(fish), false);
  assert.equal(providers.answersChats({ providerType: "typesafe" }), false);
  assert.ok(providers.answersChats({ providerType: "openai" }));
});

test("its free models come first and keep one speed", () => {
  const models = connectionSpeechModels({ providerType: "fish_audio", models: ["s3-pro-free", "s3-pro"] });
  assert.deepEqual(models, [
    { id: "s3-pro-free", max_speed: 1 },
    { id: "s3-pro", max_speed: 2 },
  ]);
});
