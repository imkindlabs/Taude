// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
await import("../src/i18n/en/surfaces.ts");
const { ar } = await import("../src/i18n/locales/ar.ts");
const { sv } = await import("../src/i18n/locales/sv.ts");
const { messages, translate } = await import("../src/i18n/messages.ts");

test("a sentence that runs right to left keeps its direction when a name comes first", () => {
  messages.ar = ar;
  messages.sv = sv;
  const linked = { name: "Pixel" };
  assert.equal(translate("computers.list.name", linked, "ar"), "اسم Pixel");
  assert.equal(translate("computers.devices.seen.wifi", { when: "Pixel" }, "ar"), `\u200FPixel${ar.computers.devices.seen.wifi.slice(6)}`);
  assert.equal(translate("computers.add.ssh", undefined, "ar"), "SSH");
  assert.equal(translate("computers.add.added", linked, "sv"), "Pixel har lagts till");
});

test("each text finds its own direction in those languages, code and marked parts excepted", () => {
  assert.match(
    readSrc("index.css"),
    /html:is\(:lang\(ar\), :lang\(fa\), :lang\(he\)\) \{\s+text-align: left;\s+:where\(:not\(pre, pre \*, code, code \*, kbd, \[dir\], \[dir\] \*, svg, svg \*\)\) \{\s+unicode-bidi: plaintext;/,
  );
});
