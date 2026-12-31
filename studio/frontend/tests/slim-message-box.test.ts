// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { readSrc } from "./helpers/kit.ts";

test("the message box is one line for as long as the text fits, unless a pill needs the second", () => {
  const thread = readSrc("components/assistant-ui/thread.tsx");
  assert.match(thread, /const slim =\s+fitsBesideButtons &&\s+!hasAttachments &&/);
  // What did not fit once has to get shorter first, or the box would flip between one row and two.
  assert.match(thread, /rows > 1 && el\.closest\("\[data-slim\]"\)\) setWrapLength\(el\.value\.length\);/);
  assert.match(thread, /data-slim=\{slim \? "true" : undefined\}/);
  assert.match(readSrc("hooks/use-composer-pill-fit.ts"), /toggleAttribute\("data-pills", /);
  assert.match(readSrc("index.css"), /\.unsloth-composer-line\[data-slim\]:not\(\[data-pills\]\) \{/);
});

test("the Compare page has the same one-line box, with Compare and the permission under it", () => {
  const compare = readSrc("features/chat/shared-composer.tsx");
  assert.match(compare, /data-slim=\{slim \? "true" : undefined\}/);
  assert.match(compare, /ta\.closest\("\[data-slim\]"\)\) setWrapLength\(ta\.value\.length\);/);
  assert.ok(compare.indexOf("onClick={handleExitCompare}") > compare.indexOf("aui-composer-send"), "Compare is in the box again");
  assert.match(compare, /<PermissionModeComposerPill side="top" underBox=\{true\} \/>/);
});
