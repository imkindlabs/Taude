// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { installLocalStorageFake, readSrcAsync } from "./helpers/kit.ts";

installLocalStorageFake();

const {
  DEFAULT_CUSTOMIZATION,
  sanitizeCustomization,
  sidebarNavShown,
} = await import("../src/features/settings/stores/appearance-custom-store.ts");

const shown = (over: Partial<typeof DEFAULT_CUSTOMIZATION>, side: "chat" | "code") => [
  ...sidebarNavShown(sanitizeCustomization(over), side),
];

test("what is ticked shows, Projects like every other row", () => {
  assert.deepEqual(
    shown({}, "chat"),
    DEFAULT_CUSTOMIZATION.sidebarNav.filter((entry) => entry.pinned).map((entry) => entry.id),
  );
  assert.ok(shown({}, "chat").includes("projects"));
  const put = DEFAULT_CUSTOMIZATION.sidebarNav.map((entry) => ({ ...entry, pinned: entry.id === "video" }));
  assert.deepEqual(shown({ sidebarNav: put }, "chat"), ["video"]);
});

test("Code has its own ticks, none to begin with", () => {
  assert.deepEqual(shown({}, "code"), []);
  assert.deepEqual(shown({ sidebarNavCode: ["tasks", "hub"] }, "code"), ["tasks", "hub"]);
  assert.deepEqual(
    sanitizeCustomization({ sidebarNavCode: ["tasks", "tasks", "nonsense"] }).sidebarNavCode,
    ["tasks"],
  );
});

// Pinned folder ids are not in the Projects list, so range-select uses the row's own list.
test("folders range-select within the list the row is in", async () => {
  const sidebar = await readSrcAsync("components/app-sidebar.tsx");
  assert.match(
    sidebar,
    /function handleProjectSelectionClick\(\n\s*event: React\.MouseEvent,\n\s*projectId: string,\n(?:\s*\/\/[^\n]*\n)*\s*orderedIds: string\[\],/,
  );
  assert.match(
    sidebar,
    /const sameList = anchorId !== null && orderedIds\.includes\(anchorId\);/,
  );
  assert.match(sidebar, /rangeBetween\(orderedIds, anchorId, projectId\)/);
  assert.match(
    sidebar,
    /handleProjectSelectionClick\(\n\s*event,\n\s*project\.id,\n\s*order\.selectionIds \?\? order\.orderedIds,\n\s*\)/,
  );
  const handler = sidebar.slice(
    sidebar.indexOf("function handleProjectSelectionClick("),
    sidebar.indexOf("function selectProjectForContextMenu("),
  );
  assert.ok(!handler.includes("projectRowIds"), "the handler still reads projectRowIds");
});

test("the sidebar and the window that edits it ask the same question", async () => {
  const sidebar = await readSrcAsync("components/app-sidebar.tsx");
  const customizer = await readSrcAsync("features/settings/components/sidebar-nav-customizer.tsx");
  assert.match(sidebar, /const shownNavIds = sidebarNavShown\(\{ sidebarNav, sidebarNavCode \}, workspaceMode\);/);
  assert.match(
    sidebar,
    /placeNavRows\(\s*sidebarNav\s*\.filter\(\(item\) => navItemOffered\(item\.id, rolePlay\)\)\s*\.map\(\(item\) => \(\{ id: item\.id, pinned: shownNavIds\.has\(item\.id\) \}\)\),/,
  );
  assert.match(customizer, /const shown = sidebarNavShown\(customization, side\);/);
  assert.match(customizer, /isShown: \(item: SidebarNavItemPref\) => shown\.has\(item\.id\)/);
});

test("Edit sidebar changes the same choices as Settings", async () => {
  const dialog = await readSrcAsync("features/settings/components/edit-sidebar-dialog.tsx");
  assert.match(dialog, /const \{ side, setSide, items, isShown, setShown, reorder \} = useSidebarNavChoices\(\);/);
  assert.match(await readSrcAsync("components/app-sidebar.tsx"), /useEditSidebarDialog\.getState\(\)\.setOpen\(true\)/);
});
