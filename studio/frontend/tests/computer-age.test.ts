// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";

import { installLocalStorageFake, readSrc } from "./helpers/kit.ts";
import { loadWithStubs } from "./helpers/module-stubs.ts";

type Age = "older" | "newer" | "same";
type Said = { text: string; button?: { label: string; onClick: () => void } };

const DESK = { id: "0011223344556677", name: "Desk", ssh: null };
const BOX = { id: "8899aabbccddeeff", name: "gpu-box", ssh: { host: "ada@gpu-box" } };

const { store } = installLocalStorageFake();
const said: Said[] = [];
const updating: unknown[] = [];

const { tellAge } = loadWithStubs<{ tellAge: (computer: { id: string; name: string }, age?: Age | null) => Promise<void> }>(
  new URL("../src/features/computers/age.ts", import.meta.url),
  {
    "@/i18n": { translate: (key: string, values?: { name?: string }) => `${key}${values?.name ? ` ${values.name}` : ""}` },
    "@/lib/toast": {
      toast: (text: string, how: { action?: Said["button"] }) => said.push({ text, ...(how.action ? { button: how.action } : {}) }),
    },
    "./store": {
      useComputersStore: {
        getState: () => ({ refresh: async () => [DESK, BOX], setUpdating: (one: unknown) => updating.push(one) }),
      },
    },
  },
);

beforeEach(() => {
  store.clear();
  said.length = 0;
  updating.length = 0;
});

test("another Bleep over there is said once, and again when that changes", async () => {
  await tellAge(DESK, undefined);
  await tellAge(DESK, null);
  await tellAge(DESK, "same");
  assert.deepEqual(said, []);
  await tellAge(DESK, "older");
  await tellAge(DESK, "older");
  assert.deepEqual(said, [{ text: "computers.age.olderThere Desk" }]);
  await tellAge(DESK, "newer");
  assert.equal(said[1].text, "computers.age.newerThere Desk");
  await tellAge(DESK, "same");
  await tellAge(DESK, "older");
  assert.equal(said.length, 3);
});

test("one reached over SSH can be updated from the hint", async () => {
  await tellAge(BOX, "older");
  assert.equal(said[0].text, "computers.age.olderOverSsh gpu-box");
  said[0].button?.onClick();
  assert.deepEqual(updating, [BOX]);
  await tellAge(BOX, "newer");
  assert.equal(said[1].button, undefined);
});

test("only one that is older and reached over SSH has the button in the list", () => {
  assert.match(readSrc("features/computers/computers-section.tsx"), /\{age === "older" && computer\.ssh \? \(\s*<Button[^>]*onClick=\{\(\) => setUpdating\(computer\)\}/);
});

test("working on another computer does not open that one's welcome", () => {
  assert.match(readSrc("features/onboarding/onboarding-mount.tsx"), /if \(!settled \|\| farComputer \|\| isAutomated/);
});
