// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { readSrc } from "./helpers/kit.ts";

const MENU = readSrc("features/chat/components/chat-header-menu.tsx");

test("the chat menu holds what is used often, the rest is one step further", () => {
  const body = MENU.slice(MENU.indexOf("      <OpenInSubmenu menu={menu} />"), MENU.indexOf("function OpenInSubmenu("));
  const marks = [
    "<OpenInSubmenu",
    "<DropdownMenuSeparator",
    "menu.togglePin",
    "menu.toggleUnread",
    "menu.rename",
    "<DropdownMenuSeparator",
    "shell.sections.moveTo",
    "menu.fork",
    "menu.copyLink",
    "<PermissionSubmenu />",
    "chatMenu.others",
    "chatMenu.compact",
    "<ViewSubmenu />",
    "chatMenu.copy",
    "common.export",
    "chatMenu.addScheduledTask",
    "<UploadToChatFolderItem",
    "menu.archive",
    "common.delete",
  ];
  let at = 0;
  for (const mark of marks) {
    const next = body.indexOf(mark, at);
    assert.ok(next >= 0, `${mark} out of order`);
    at = next + mark.length;
  }
});

test("each letter in the chat menu picks one entry", () => {
  const letters = [...MENU.matchAll(/ accel="(\w+)"/g)].map((found) => found[1]);
  assert.deepEqual(letters, ["P", "U", "R", "F", "L", "A", "Delete"]);
});

test("the chat menu brings no icons, except how its pull request stands", () => {
  const body = MENU.slice(MENU.indexOf("function ChatMenuItems("), MENU.indexOf("export function ChatHeaderMenu("));
  assert.doesNotMatch(body, /<HugeiconsIcon/);
  assert.match(body, /sign=\{<PullSign pull=\{pull\}/);
});

test("the folder items and their separator share one condition", () => {
  const folder = readSrc("features/chat/components/open-chat-folder-item.tsx");
  assert.equal(
    folder.match(/const sandboxSessionId = chatFolderSessionId\(item\);/g)
      ?.length,
    2,
  );
  assert.match(
    folder,
    /export function chatFolderSessionId\(item: SidebarItem\): string \| undefined \{/,
  );
});
