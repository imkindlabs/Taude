// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import postcss, { type ChildNode, type Container } from "postcss";
import { installLocalStorageFake, readSrc, readText } from "./helpers/kit.ts";

const { store } = installLocalStorageFake();
const attributes = new Map<string, string>();
Object.assign(globalThis.document, {
  documentElement: {
    style: { setProperty() {}, removeProperty() {} },
    setAttribute: (name: string, value: string) => attributes.set(name, value),
    removeAttribute: (name: string) => attributes.delete(name),
    toggleAttribute() {},
    classList: { toggle() {} },
  },
});
const { applyCustomizationToDocument, DEFAULT_CUSTOMIZATION, sanitizeCustomization, useAppearanceCustomStore } = await import(
  "../src/features/settings/stores/appearance-custom-store.ts"
);
const KEY = "unsloth_appearance_customization";

test("boxy is the default and what an unknown value falls back to", () => {
  assert.equal(DEFAULT_CUSTOMIZATION.corners, "boxy");
  for (const corners of [undefined, null, 3, "square"])
    assert.equal(sanitizeCustomization({ corners }).corners, "boxy");
});

test("a choice is stored, and read again at the next start", async () => {
  useAppearanceCustomStore.getState().patch({ corners: "round" });
  assert.equal(JSON.parse(store.get(KEY) ?? "null").state.customization.corners, "round");
  store.set(KEY, (store.get(KEY) ?? "").replace('"round"', '"mixed"'));
  await useAppearanceCustomStore.persist.rehydrate();
  assert.equal(useAppearanceCustomStore.getState().customization.corners, "mixed");
});

test("the choice is on the page as an attribute, and boxy leaves none", () => {
  for (const corners of ["mixed", "round"] as const) {
    applyCustomizationToDocument({ ...DEFAULT_CUSTOMIZATION, corners }, "light");
    assert.equal(attributes.get("data-corners"), corners);
  }
  applyCustomizationToDocument(DEFAULT_CUSTOMIZATION, "light");
  assert.ok(!attributes.has("data-corners"));
});

test("it is there before the first drawing and through a reload", () => {
  const main = readSrc("main.tsx");
  const set = main.indexOf("applyCorners(useAppearanceCustomStore.getState().customization.corners);");
  assert.ok(set > 0 && set < main.indexOf("createRoot(rootElement)"));
  assert.match(readText("../public/reload-snapshot.js"), /appearanceAttributes = \[[^\]]*"data-corners"/);
});

test("every rule in corners.css lies under data-corners, so boxy is index.css alone", () => {
  const UNDER = /^(?:\[data-corners(?:="(?:mixed|round)")?\]$|:where\(\[data-corners(?:="(?:mixed|round)")?\]\)(?:$| ))/;
  const loose: string[] = [];
  let rules = 0;
  const look = (within: Container<ChildNode>) => {
    within.each((node) => {
      if (node.type === "comment") return;
      if (node.type === "atrule" && node.nodes) return look(node);
      if (node.type !== "rule") return void loose.push(node.toString());
      rules += 1;
      loose.push(...node.selectors.filter((selector) => !UNDER.test(selector)));
    });
  };
  look(postcss.parse(readSrc("corners.css")));
  assert.ok(rules > 5);
  assert.deepEqual(loose, []);
});
