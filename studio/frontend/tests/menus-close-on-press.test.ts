// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";

const read = (path: string) => readFileSync(new URL(`../src/${path}`, import.meta.url), "utf8").replace(/\r\n/g, "\n");

test("a press on the message box closes the + menu, while the caret going back there does not", () => {
  const parts = read("components/assistant-ui/plus-menu-parts.tsx");
  const props = parts.slice(parts.indexOf("const contentProps = {"), parts.indexOf("const onKeyDown ="));
  assert.match(props, /onFocusOutside: \(event: Event\) => \{\s*if \([^\n]*COMPOSER_SURFACE_SELECTOR\)\) event\.preventDefault\(\);/);
  assert.match(props, /onPointerDownOutside: \(event: Event\) => \{\s*if \([^\n]*PLUS_SELECTOR\)\) event\.preventDefault\(\);/);
  assert.doesNotMatch(props, /onInteractOutside/, "that one covers presses and focus alike");
  // The + closes the menu itself; closed by the press as well, its click would open it again.
  assert.match(read("components/assistant-ui/thread.tsx"), /className="unsloth-composer-plus"/);
});

test("a pick in the message box's model list is done, also of the model in use", () => {
  assert.match(
    read("components/assistant-ui/composer-model-picker/composer-model-picker.tsx"),
    /closeOnPick\.current = smallScreen \|\| effortElsewhere;/,
  );
  assert.match(read("features/chat/components/composer-footer.tsx"), /<ComposerModelPicker [^>]*effortElsewhere=\{true\}/);
});
