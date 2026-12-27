// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { keyIsTheShells } from "../src/features/terminal/keys.ts";

const key = (code: string, held: Partial<Record<"ctrlKey" | "metaKey" | "altKey" | "shiftKey", boolean>> = {}) => ({
  ctrlKey: false,
  metaKey: false,
  altKey: false,
  shiftKey: false,
  code,
  ...held,
});

test("the shell gets its keys, also those that Bleep uses elsewhere", () => {
  for (const code of ["KeyK", "KeyB", "KeyR", "KeyL", "KeyF"]) assert.equal(keyIsTheShells(key(code, { ctrlKey: true }), false), "shell", code);
  assert.equal(keyIsTheShells(key("Enter"), false), "shell");
  assert.equal(keyIsTheShells(key("KeyQ", { ctrlKey: true, altKey: true }), false), "shell", "AltGr writes a letter");
});

test("Ctrl+C stops a command, and copies when text is marked", () => {
  assert.equal(keyIsTheShells(key("KeyC", { ctrlKey: true }), false), "shell");
  assert.equal(keyIsTheShells(key("KeyC", { ctrlKey: true }), true), "copy");
  assert.equal(keyIsTheShells(key("KeyC", { metaKey: true }), true), "copy");
  assert.equal(keyIsTheShells(key("KeyV", { ctrlKey: true }), false), "paste");
  assert.equal(keyIsTheShells(key("KeyV", { ctrlKey: true, shiftKey: true }), false), "paste");
});

test("the shortcut that opens the terminal works in it, and so do the Mac's", () => {
  assert.equal(keyIsTheShells(key("Backquote", { ctrlKey: true }), false), "app");
  assert.equal(keyIsTheShells(key("KeyN", { metaKey: true }), false), "app");
});
