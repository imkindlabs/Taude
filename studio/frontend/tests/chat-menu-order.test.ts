// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";

import { installLocalStorageFake, readSrc, registerBundlerResolver } from "./helpers/kit.ts";

registerBundlerResolver();
const { store, fireWindowEvent } = installLocalStorageFake();
const {
  PLUS_MENU_ORDER,
  PLUS_MENU_PINS_STORAGE_KEY,
  normalizePlusMenuOrder,
  reorderPlusSection,
  plusMenuAtDefaults,
  plusMenuGroups,
  plusHeadingLabel,
  usePlusMenuPrefsStore,
} = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");

type Order = import("../src/features/chat/stores/plus-menu-prefs-store.ts").PlusMenuEntry[];
const section = (order: Order, heading: string | null, opts?: { projectsLast?: boolean }) =>
  plusMenuGroups(order, opts).find((group) => group.heading === heading)?.items ?? [];

test("deep research and browser use are menu items, shown by default", () => {
  assert.ok(PLUS_MENU_ORDER.includes("deepResearch"));
  assert.ok(PLUS_MENU_ORDER.includes("browserUse"));
  const { pins } = usePlusMenuPrefsStore.getInitialState();
  assert.equal(pins.deepResearch, true);
  assert.equal(pins.browserUse, true);
});

test("the default Tools order: search, skills, MCP, create image, research", () => {
  const { order } = usePlusMenuPrefsStore.getInitialState();
  assert.deepEqual(section(order, "heading:tools"), [
    "webSearch", "tools", "skills", "mcp", "createImage", "deepResearch", "readAloud",
  ]);
  assert.deepEqual(section(order, "heading:add"), ["addFiles", "library", "projects"]);
  const saved = PLUS_MENU_ORDER.filter((id) => id !== "memory").reverse();
  const restored = normalizePlusMenuOrder(saved);
  assert.equal(restored[restored.indexOf("savedPrompts") + 1], "memory");
});

test("a saved order drops unknown ids and slots new ones after their default neighbour", () => {
  // Saved before this release: no deep research or browser use, one retired id.
  const saved = ["memory", "chatWithFiles", "retired", "mcp", "memory"];
  const order = normalizePlusMenuOrder(saved);
  assert.equal(order.length, PLUS_MENU_ORDER.length - 3);
  assert.ok(!order.some((id) => id.startsWith("heading:")));
  assert.deepEqual(order.slice(0, 2), ["addFiles", "library"]);
  const oldDefault = ["chatWithFiles", "skills", "browserUse", "mcp", "deepResearch", "computerUse", "memory", "projects", "enhancePrompt", "savedPrompts", "compareChat", "exportChat", "characters"];
  assert.deepEqual(normalizePlusMenuOrder(oldDefault), PLUS_MENU_ORDER);
  assert.deepEqual(normalizePlusMenuOrder(oldDefault.filter((id) => id !== "memory")), PLUS_MENU_ORDER);
  assert.equal(new Set(order).size, order.length);
  assert.ok(!order.includes("retired" as never));
  // The user's own items keep their relative order.
  const mine = order.filter((id) => ["memory", "chatWithFiles", "mcp"].includes(id));
  assert.deepEqual(mine, ["memory", "chatWithFiles", "mcp"]);
  const fresh = normalizePlusMenuOrder(PLUS_MENU_ORDER.filter((id) => id !== "browserUse"));
  assert.equal(fresh[fresh.indexOf("chatWithFiles") + 1], "browserUse");
  // A menu saved while MCP and Skills shared one row gets Skills back.
  assert.deepEqual(normalizePlusMenuOrder(PLUS_MENU_ORDER.filter((id) => id !== "skills")), PLUS_MENU_ORDER);
  assert.deepEqual(normalizePlusMenuOrder(undefined), PLUS_MENU_ORDER);
});

test("the panel lists every item in the saved order, cut at its headings", () => {
  const order = normalizePlusMenuOrder(["mcp", "deepResearch", "browserUse"]);
  assert.deepEqual(order.filter((id) => ["mcp", "deepResearch", "browserUse"].includes(id)), ["mcp", "deepResearch", "browserUse"]);
  const groups = plusMenuGroups(order);
  assert.equal(groups.reduce((n, group) => n + group.items.length, 0) + 3, PLUS_MENU_ORDER.length);
});

test("any row moves into any section, and a heading can be renamed, removed or added", () => {
  const state = usePlusMenuPrefsStore.getState();
  state.resetMenu();
  const order: Order = usePlusMenuPrefsStore.getState().order.filter((id) => id !== "addFiles");
  order.splice(order.indexOf("heading:chat") + 1, 0, "addFiles");
  state.setOrder(order);
  assert.equal(section(usePlusMenuPrefsStore.getState().order, "heading:chat")[0], "addFiles");
  state.renameHeading("heading:tools", "  Agents  ");
  assert.equal(plusHeadingLabel("heading:tools", usePlusMenuPrefsStore.getState().headingLabels, String), "Agents");
  state.renameHeading("heading:tools", "");
  assert.deepEqual(usePlusMenuPrefsStore.getState().headingLabels, {});
  state.removeHeading("heading:add");
  const removed = usePlusMenuPrefsStore.getState().order;
  assert.ok(!removed.includes("heading:add"));
  assert.deepEqual(normalizePlusMenuOrder(removed), removed);
  assert.equal(plusMenuGroups(removed)[0].heading, null);
  assert.deepEqual(plusMenuGroups(removed)[0].items.slice(0, 2), ["library", "projects"]);
  state.addHeading();
  const added = usePlusMenuPrefsStore.getState();
  const id = added.order[0] as `heading:${string}`;
  assert.equal(plusHeadingLabel(id, added.headingLabels, String), "New section");
  assert.equal(plusMenuAtDefaults(added.pins, added.order, added), false);
  added.resetMenu();
  const reset = usePlusMenuPrefsStore.getState();
  assert.deepEqual(reset.order, PLUS_MENU_ORDER);
  assert.equal(plusMenuAtDefaults(reset.pins, reset.order, reset), true);
});

test("an install that saved pins before ordering existed gets the default order and new pins", async () => {
  store.set(
    PLUS_MENU_PINS_STORAGE_KEY,
    JSON.stringify({ state: { pins: { chatWithFiles: false, skills: true } }, version: 1 }),
  );
  await usePlusMenuPrefsStore.persist.rehydrate();
  const state = usePlusMenuPrefsStore.getState();
  assert.deepEqual(state.order, PLUS_MENU_ORDER);
  assert.equal(state.pins.chatWithFiles, true);
  assert.equal(state.pins.browserUse, true);
  state.setOrder(["projects", ...PLUS_MENU_ORDER]);
  assert.equal(usePlusMenuPrefsStore.getState().order[0], "projects");
  usePlusMenuPrefsStore.getState().resetMenu();
  assert.deepEqual(usePlusMenuPrefsStore.getState().order, PLUS_MENU_ORDER);
});

test("both + menus render from the saved order, with no hard-coded browser use slot", () => {
  for (const path of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(path);
    assert.match(src, /plusMenuGroups\(plusOrder[,)]/, path);
    assert.match(src, /browserUse: <BrowserAgentMenuItem \/>/, path);
    assert.ok(!src.includes('pinnedPlusItems.includes("chatWithFiles")'), path);
  }
});

test("dragging a chat menu row stays inside the list and saves the order once, on drop", () => {
  const src = readSrc("features/settings/components/chat-menu-order-list.tsx");
  // A hard stop at the list: the row no longer slides over the fixed rows or the heading.
  assert.match(src, /dragConstraints=\{bounds\}\s*dragElastic=\{0\}/);
  // Swaps go to a local draft; the persisted store (read by both + menus) only takes the drop.
  assert.match(src, /values=\{shown\}\s*onReorder=\{setDraft\}/);
  assert.match(src, /onDragEnd=\{onDrop\}/);
  assert.match(src, /if \(draftRef\.current\) \{\s*setOrder\(draftRef\.current\);/);
  // layoutScroll on the settings pane would double-count its scroll against the constraints.
  assert.ok(!readSrc("features/settings/settings-dialog.tsx").includes("layoutScroll"));
});

test("Deep research has no fixed slot in the panel; it follows the saved order", () => {
  const src = readSrc("components/assistant-ui/thread.tsx");
  assert.ok(!src.includes("deepResearchWithTools"));
});

test("Settings lists every row and heading in one draggable list; every item keeps its switch", () => {
  const src = readSrc("features/settings/components/chat-menu-order-list.tsx");
  assert.match(src, /isPlusMenuHeading\(entry\)[\s\S]{0,120}<HeadingRow/);
  const row = src.slice(src.indexOf("function ItemRow"), src.indexOf("function HeadingRow"));
  assert.match(row, /<Switch[^>]*checked=\{shown\}[^>]*onCheckedChange=\{\(\) => togglePin\(id\)\}/);
  const heading = src.slice(src.indexOf("function HeadingRow"), src.indexOf("export function ChatMenuOrderList"));
  assert.match(heading, /renameHeading\(id, draft\.trim\(\) ===/);
  assert.match(heading, /onClick=\{\(\) => removeHeading\(id\)\}/);
  assert.match(src, /onClick=\{addHeading\}/);
});

test("a switched-off item is gone from both panels, search included", () => {
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    assert.match(readSrc(file), /plusPins\[key as PlusMenuItemId\] !== false &&/, file);
  }
});

test("both menus draw their rows with one component: lines between groups, the last group behind More", () => {
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /\.filter\(\(group\) => group\.rows\.length > 0\);/, file);
    assert.match(src, /<PlusMenuRows\s+groups=\{groups\}\s+query=\{query\}/, file);
  }
  const rows = readSrc("components/assistant-ui/plus-menu-rows.tsx");
  assert.match(rows, /group\.heading === PLUS_MENU_MORE/);
  // A section the user named keeps its name; the built-in ones need none in so small a menu.
  assert.match(rows, /group\.heading && headings\[group\.heading\] \? \(\s*<PlusMenuSection>/);
  assert.equal(plusHeadingLabel("heading:chat", {}, String), "settings.chat.menu.more");
});

test("moving a row within its section leaves every other item where it was", () => {
  const order = ["chatWithFiles", "enhancePrompt", "skills", "savedPrompts", "mcp"] as const;
  assert.deepEqual(reorderPlusSection([...order], ["mcp", "chatWithFiles", "skills"]), [
    "mcp",
    "enhancePrompt",
    "chatWithFiles",
    "savedPrompts",
    "skills",
  ]);
});

test("a menu change in another tab applies here, so this tab never sends a stale copy", () => {
  store.set(
    PLUS_MENU_PINS_STORAGE_KEY,
    JSON.stringify({ state: { pins: { mcp: true }, pinnedPromptIds: ["p9"] }, version: 1 }),
  );
  fireWindowEvent("storage", { key: PLUS_MENU_PINS_STORAGE_KEY });
  const menu = usePlusMenuPrefsStore.getState();
  assert.equal(menu.pins.mcp, true);
  assert.deepEqual(menu.pinnedPromptIds, ["p9"]);
});

test("Reset to default greys out only while the menu is at its defaults", () => {
  const initial = usePlusMenuPrefsStore.getInitialState();
  assert.equal(plusMenuAtDefaults(initial.pins, initial.order), true);
  assert.equal(plusMenuAtDefaults({ ...initial.pins, mcp: !initial.pins.mcp }, initial.order), false);
  assert.equal(plusMenuAtDefaults(initial.pins, [...initial.order].reverse()), false);
});

test("Chat with files leads More, and Enhance prompt has an empty-draft hint", () => {
  const { order } = usePlusMenuPrefsStore.getInitialState();
  assert.equal(section(order, "heading:chat")[0], "chatWithFiles");
  const saved = PLUS_MENU_ORDER.filter((id) => id !== "enhancePrompt");
  const restored = normalizePlusMenuOrder(saved);
  assert.equal(restored[restored.indexOf("computerUse") + 1], "enhancePrompt");
  assert.match(readSrc("features/settings/tabs/chat-tab.tsx"), /id: "enhancePrompt",/);
  const thread = readSrc("components/assistant-ui/thread.tsx");
  assert.match(thread, /enhancePrompt: enhancePromptNode,/);
  assert.doesNotMatch(thread, /id === "savedPrompts" \? enhancePromptNode/);
  assert.match(thread, /!composerHasDraft\s*\?\s*t\("chatComposer\.enhanceNeedsText"\)/);
});

test("More ends with a row that opens Settings at the Chat menu section", () => {
  assert.match(
    readSrc("components/assistant-ui/plus-menu-rows.tsx"),
    /openDialog\("chat", \{ scrollTarget: "chat-menu" \}\)/,
  );
  assert.match(readSrc("features/settings/tabs/chat-tab.tsx"), /scrollTarget !== "chat-menu"/);
});

test("both + menus are small, and stand at the message box's edge", async () => {
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /usePlusMenuPlacement\(plusRef, /);
    assert.match(src, /avoidCollisions=\{!placement\}/);
    // Only the list of commands is wider: each of them says what it does.
    assert.match(src, /style=\{plusPanelStyle\(placement, (commandRows \? Math\.max\(plusWidth, 55\) : )?plusWidth\)\}/);
  }
  assert.match(readSrc("components/assistant-ui/plus-menu-parts.tsx"), /closest<HTMLElement>\(COMPOSER_SURFACE\)/);
  const rows = readSrc("components/assistant-ui/plus-menu-rows.tsx");
  // Never wider than a narrow message box, never narrower than its words need.
  assert.match(rows, /max\(min\(\$\{placement\.width\}px, calc\(\$\{SMALL\}px \* var\(--ui-space-scale, 1\)\)\)/);
});

test("typing in the + panel searches it, and a pick takes the query back out of the draft", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.match(parts, /onOpenAutoFocus: \(event: Event\) => \{\s*event\.preventDefault\(\);/);
  assert.match(parts, /window\.addEventListener\("keydown", onKey, true\)/);
  assert.match(parts, /event\.key === "Escape"[\s\S]{0,140}onCloseRef\.current\(\)/);
  assert.match(parts, /document\.addEventListener\(ITEM_SELECT, onPick, true\)/);
  assert.match(parts, /flushSync\(\(\) => setTextRef\.current\(before\)\)/);
  assert.match(parts, /const onPick = restoreDraft;/);
  // Restoring the draft must not empty the query before the picked row's onSelect reads it.
  assert.match(parts, /picked\.current = \(opened \? typed\.slice\(1\) : typed\)\.trim\(\);\s*flushSync/);
  assert.match(parts, /\? \(picked\.current \?\? \(viaAt \? untriggered : typed\)\.trim\(\)\)/);
  assert.match(parts, /if \(data !== "@" && data !== "\/"\) return;/);
  assert.match(parts, /const PASTE_SKILL = \/\(\?:\^\|\\s\)\(:\[a-z\]\{2\}\)\$\/;/);
  assert.match(parts, /if \(before && \(data === "\/" \|\| !\/\\s\$\/\.test\(before\)\)\) return;/);
  assert.match(parts, /if \(atGone\) onCloseRef\.current\(\);/);
  assert.match(parts, /if \(isSlashCommand\(textRef\.current\)\) return onCloseRef\.current\(\);/);
  // On the document, checked against the current node: dictation remounts the textarea.
  assert.match(parts, /document\.addEventListener\("input", onInput, true\);/);
  assert.match(parts, /if \(!input \|\| event\.target !== input\) return;/);
  assert.match(readSrc("components/assistant-ui/plus-menu-skills.tsx"), /refreshSkillsCatalog\(\);\s*\}, \[searching\]\);/);
  // A refresh in flight holds the no-match close, or a skill written since load could never show.
  assert.match(readSrc("components/assistant-ui/plus-menu-skills.tsx"), /pending: searching && \(!settled \|\| loading\)/);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    assert.match(readSrc(file), /skillMatches\.length === 0 && !skillsPending && !imagePickerOpen/, file);
  }
  // Enhance's own field runs without a menu pick, so it restores the draft before rewriting it.
  assert.match(readSrc("components/assistant-ui/thread.tsx"), /onClose=\{\(\) => \{[\s\S]{0,140}search\.restoreDraft\(\);\s*setPlusMenuOpen\(false\);/);
  assert.match(parts, /const hay = \[label, SEARCH_LABELS\[key\], SEARCH_KEYWORDS\[key\]\]/);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /onKeyDown=\{search\.onKeyDown\}/);
    assert.match(src, /\{\.\.\.search\.contentProps\}/);
    assert.match(src, /onOpenChange=\{setPlusMenuOpen\} modal=\{false\}/);
    assert.match(src, /ref=\{search\.contentRef\}/);
    assert.match(src, /else search\.reset\(\);|\} else \{\s*search\.reset\(\);/);
    assert.match(src, /const groups = plusMenuGroups\(plusOrder, \{ projectsLast: [^}]+\}\)/);
    assert.ok(!src.includes("plusMoreDescription"));
    assert.match(src, /<PlusMenuQueryContext\.Provider value=\{query\}>/);
  }
});

test("on rows say how to turn them off instead of showing a tick", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.match(parts, /return `Turn \$\{\/\^\[A-Z\]\{2,\}\/\.test\(label\) \? label : label\.toLowerCase\(\)\} off`;/);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    const menu = src.slice(src.indexOf("const plusMenuNodes"), src.indexOf("<PlusMenuRows"));
    assert.ok(!/Tick02Icon|MenuTickIcon/.test(menu), `${file}: a + menu row still draws a tick`);
    assert.match(menu, /plusOffText\("Web search"\)/);
  }
  const css = readSrc("index.css");
  assert.match(css, /\.plus-menu-section \{\s*position: sticky;/);
  assert.match(css, /\.plus-menu-section\[data-stuck\]::after \{/);
});

test("a + menu still on the v1 defaults moves to the new layout; changing its order or pins keeps it", async () => {
  const { migrateV1Defaults, PLUS_MENU_ORDER } = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  const v1Order = ["deepResearch", "chatWithFiles", "browserUse", "computerUse", "mcp", "skills", "memory", "enhancePrompt", "savedPrompts", "compareChat", "exportChat", "projects", "characters"];
  const v1Pins = { deepResearch: true, chatWithFiles: true, browserUse: true, computerUse: true, mcp: false, skills: true };
  const moved = migrateV1Defaults({ pins: v1Pins, order: v1Order });
  assert.equal(moved.pins.mcp, true);
  assert.deepEqual(moved.order, PLUS_MENU_ORDER);
  const reordered = ["skills", ...v1Order.filter((id) => id !== "skills")];
  assert.deepEqual(migrateV1Defaults({ pins: v1Pins, order: reordered }).order, reordered);
  assert.equal(migrateV1Defaults({ pins: { ...v1Pins, memory: true }, order: v1Order }).pins.mcp, false);
});

test("a + menu still on the v2 default order moves to the panel's; a reordered one stays", async () => {
  const { migrateV2Order, migrateLayoutDefaults, PLUS_MENU_LAYOUT } = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  const v2Order = ["deepResearch", "chatWithFiles", "browserUse", "mcp", "computerUse", "skills", "memory", "enhancePrompt", "savedPrompts", "compareChat", "projects", "characters", "exportChat"];
  assert.deepEqual(migrateV2Order({ order: v2Order }).order, PLUS_MENU_ORDER);
  const reordered = ["skills", ...v2Order.filter((id) => id !== "skills")];
  assert.deepEqual(migrateV2Order({ order: reordered }).order, reordered);
  const v1Order = ["deepResearch", "chatWithFiles", "browserUse", "computerUse", "mcp", "skills", "memory", "enhancePrompt", "savedPrompts", "compareChat", "exportChat", "projects", "characters"];
  const v1Pins = { deepResearch: true, chatWithFiles: true, browserUse: true, computerUse: true, mcp: false, skills: true };
  assert.deepEqual(migrateLayoutDefaults({ pins: v1Pins, order: v1Order }).order, PLUS_MENU_ORDER);
  assert.equal(PLUS_MENU_LAYOUT, 6);
});

test("a + menu still on the layout 4 order moves Create image above Deep research; a reordered one stays", async () => {
  const { migrateV4Order } = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  const v4Order = [
    "heading:add", "addFiles", "library", "projects",
    "heading:tools", "webSearch", "tools", "createImage", "chatWithFiles", "skills", "browserUse", "mcp", "deepResearch", "computerUse",
    "heading:chat", "enhancePrompt", "savedPrompts", "memory", "characters", "assistants", "compareChat", "exportChat", "connectedApps", "skillList",
  ];
  assert.deepEqual(migrateV4Order({ order: v4Order }).order, PLUS_MENU_ORDER);
  assert.deepEqual(migrateV4Order({ order: v4Order.filter((id) => id !== "skillList") }).order, PLUS_MENU_ORDER);
  const reordered = ["mcp", ...v4Order.filter((id) => id !== "mcp" && id !== "skills")] as Order;
  assert.deepEqual(migrateV4Order({ order: reordered }).order, reordered);
});

test("the wide panel becomes the small menu, but a chosen order, width or description setting stays", async () => {
  const { migrateV5Look } = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  const v5Order = [
    "heading:add", "addFiles", "library", "projects",
    "heading:tools", "webSearch", "tools", "chatWithFiles", "skills", "browserUse", "mcp", "createImage", "deepResearch", "computerUse",
    "heading:chat", "enhancePrompt", "savedPrompts", "memory", "characters", "assistants", "compareChat", "exportChat", "connectedApps", "skillList",
  ];
  assert.deepEqual(migrateV5Look({ order: v5Order, widthPercent: 100, showDescriptions: true }), {
    order: PLUS_MENU_ORDER, widthPercent: 40, showDescriptions: false,
  });
  const mine = ["mcp", ...v5Order.filter((id) => id !== "mcp")];
  const kept = migrateV5Look({ order: mine, widthPercent: 70, showDescriptions: false });
  assert.deepEqual([kept.order, kept.widthPercent, kept.showDescriptions], [mine, 70, false]);
});

test("v3 switches (top level or More) all turn on, since a switch now hides its item", async () => {
  const { migrateV3Pins } = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  const saved = { pins: { mcp: true, memory: false, characters: false } };
  assert.ok(Object.values(migrateV3Pins(saved).pins).every(Boolean));
  const allOn = { pins: { mcp: true, memory: true } };
  assert.equal(migrateV3Pins(allOn), allOn);
});

test("Projects leads Add only in a new chat, and drops to the very bottom anywhere else", () => {
  const order: Order = ["heading:add", "projects", "heading:tools", "chatWithFiles", "heading:chat", "enhancePrompt", "characters"];
  assert.deepEqual(section(order, "heading:add"), ["projects"]);
  assert.deepEqual(section(order, "heading:add", { projectsLast: true }), []);
  assert.equal(section(order, "heading:chat", { projectsLast: true }).at(-1), "projects");
  assert.deepEqual(section(["heading:chat", "characters"], "heading:chat", { projectsLast: true }), ["characters"]);
  assert.match(readSrc("components/assistant-ui/thread.tsx"), /const isNewChat = threadIsEmpty && !inProject;/);
});

test("panel rows open their dialog only once the panel has gone, so the dialog keeps focus", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.match(parts, /export function afterPlusPanelCloses\(open: \(\) => void\): void/);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /onCloseAutoFocus=\{\(event\) => \{\s*event\.preventDefault\(\);\s*runAfterPlusPanelCloses\(\);/, file);
    assert.match(src, /onSelect=\{\(\) => afterPlusPanelCloses\(\(\) => setNewProjectOpen\(true\)\)\}/, file);
    assert.match(src, /useMcpMenu\(\{ watch: false, openDialog: afterPlusPanelCloses \}\)/, file);
  }
});

test("the + panel's width stays between 40% and 100% of the composer, and descriptions can be hidden", async () => {
  const { clampPlusMenuWidth, PLUS_MENU_WIDTH } = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  assert.equal(PLUS_MENU_WIDTH.min, 40);
  assert.equal(clampPlusMenuWidth(20), 40);
  assert.equal(clampPlusMenuWidth(140), 100);
  assert.equal(clampPlusMenuWidth("wide"), 40);
  usePlusMenuPrefsStore.getState().setWidthPercent(10);
  assert.equal(usePlusMenuPrefsStore.getState().widthPercent, 40);
  usePlusMenuPrefsStore.getState().setShowDescriptions(true);
  const state = usePlusMenuPrefsStore.getState();
  assert.equal(plusMenuAtDefaults(state.pins, state.order, state), false);
  state.resetMenu();
  const reset = usePlusMenuPrefsStore.getState();
  assert.deepEqual([reset.widthPercent, reset.showDescriptions], [40, false]);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /data-plus-plain=\{plusDescriptions \? undefined : ""\}/, file);
  }
});

test("the + panel opens above the composer when only a sliver is left below, or over it with no room either side", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.match(parts, /if \(side === "bottom" && below < PANEL_MIN_BELOW && s\.top > below\) \{\s*side = "top";/);
  assert.match(parts, /const overlay = room < PANEL_MIN_OUTSIDE && a\.top > room;/);
  assert.match(readSrc("components/assistant-ui/thread.tsx"), /side=\{placement\?\.side \?\? side\}/);
});

test("a submenu opens right beside the + menu, and never past the window's edge", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.match(parts, /const beside = panel\.getBoundingClientRect\(\)\.right \+ PLUS_SUB_PANEL_GAP;/);
  assert.match(parts, /next = Math\.min\(beside, limit\) - rowRight;/);
});

test("Memory sits in More, with Character and Assistant Chat above Compare chat; the first headed default moves there", () => {
  assert.deepEqual(section(PLUS_MENU_ORDER, "heading:chat"), [
    "chatWithFiles", "browserUse", "computerUse", "enhancePrompt", "savedPrompts", "memory", "characters", "assistants", "compareChat", "exportChat", "connectedApps", "skillList",
  ]);
  const headedV1 = [
    "heading:add", "addFiles", "library", "projects",
    "heading:tools", "webSearch", "tools", "createImage", "chatWithFiles", "skills", "browserUse", "mcp", "deepResearch", "computerUse", "memory",
    "heading:chat", "enhancePrompt", "savedPrompts", "compareChat", "exportChat", "characters", "assistants",
  ] as Order;
  assert.deepEqual(normalizePlusMenuOrder(headedV1), PLUS_MENU_ORDER);
  assert.deepEqual(normalizePlusMenuOrder(headedV1.filter((id) => id !== "assistants")), PLUS_MENU_ORDER);
  const moved = [...headedV1.slice(1, 4), headedV1[0], ...headedV1.slice(4)];
  // An arrangement of its own keeps it; entries added since slot in after their default predecessor.
  const exportAt = moved.indexOf("exportChat") + 1;
  const researchAt = moved.indexOf("deepResearch") + 1;
  assert.deepEqual(normalizePlusMenuOrder(moved), [
    ...moved.slice(0, researchAt), "readAloud", ...moved.slice(researchAt, exportAt), "connectedApps", "skillList", ...moved.slice(exportAt),
  ]);
});

test("+ menu search also matches each row's label in the UI language, in both composers", async () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  const keys = [...(parts.match(/const MENU_LABEL_KEYS = new Set\(\[([\s\S]*?)\]\)/)?.[1] ?? "").matchAll(/"(\w+)"/g)].map((m) => m[1]);
  assert.ok(keys.length >= 15);
  const { en } = await import("../src/i18n/locales/en.ts");
  const { zhCN } = await import("../src/i18n/locales/zh-CN.ts").then((m) => ({ zhCN: Object.values(m)[0] as typeof en }));
  for (const key of keys) {
    assert.equal(typeof (en.settings.chat.menu as Record<string, unknown>)[key], "string", key);
  }
  assert.equal((zhCN.settings.chat.menu as Record<string, unknown>).webSearch !== undefined, true);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    assert.match(readSrc(file), /matchesPlusQuery\(key, query, searchLabel\(key\)\)/, file);
  }
});

test("the Glass + menu's copied heading follows the panel and fits its one-line clip", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.match(parts, /new MutationObserver\(\(\) => \{\s*watch\(\);\s*update\(\);\s*\}\);\s*\w+\.observe\(viewport, \{ childList: true \}\);/, "swapping in the image picker must refresh data-plus-heading");
  assert.match(parts, /if \(getComputedStyle\(heading\)\.position !== "sticky"\) continue;\s*sticky = true;\s*if \(stuck\) \{\s*pinned = heading;/, "the image picker's static labels must not be pinned over its rows");
  assert.match(readSrc("features/chat/create-image-model-picker.tsx"), /className="plus-menu-section[^"]*"[\s\S]{0,140}?style=\{\{ position: "static"/);
  const css = readSrc("index.css");
  const start = css.indexOf("html[data-glass][data-glass-menus] .composer-plus-menu[data-slot],");
  assert.notEqual(start, -1);
  const block = css.slice(start, css.indexOf("\n}\n", start));
  assert.ok(!/:has\([^)]*\)\s*[>+~ ]/.test(block), "a :has() before a combinator restyles the whole thread");
  assert.match(block, /&\[data-plus-sections\] > \[data-slot="dropdown-menu-viewport"\]::-webkit-scrollbar-track/);
  assert.match(block, /& \.plus-menu-section,\s*&\[data-plus-heading\]::after \{[^}]*white-space: nowrap;/);
  // The arriving heading pushes the copied label up, and the clip lifts with it so that heading shows in place.
  assert.match(parts, /content\.style\.setProperty\("--plus-push", `\$\{push\}px`\);/);
  assert.match(block, /clip-path: inset\(max\(0px, calc\([^;]*- var\(--plus-push, 0px\)\)\) 0 0\);/);
  assert.match(block, /translate: 0 calc\(-1 \* var\(--plus-push, 0px\)\);/);
  assert.match(block, /&::before,\s*& \.create-image-top-fade::after \{\s*content: none;/);
  assert.match(block, /&\[data-more-below\] > \[data-slot="dropdown-menu-viewport"\] \{\s*--plus-fade-bottom:/);
  assert.match(parts, /for \(const child of viewport\.children\) observer\.observe\(child\);/, "rows that grow after open must refresh data-more-below");
});

test("the + menu keeps its side and width while closing, and the panel itself never scrolls", () => {
  const parts = readSrc("components/assistant-ui/plus-menu-parts.tsx");
  assert.doesNotMatch(parts, /return open \? placement : null;/, "a null placement mid-close flashes the panel below at 420px");
  assert.match(parts, /if \(content\.scrollTop\) content\.scrollTop = 0;/);
  const css = readSrc("index.css");
  assert.match(css, /\.unsloth-plus-menu\.composer-plus-menu\[data-slot\] \{\s*position: relative;[^}]*overflow: clip;/);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /usePlusCloseOnNoResults\(noResults, \(\) => setPlusMenuOpen\(false\)\);/, file);
  }
});

test("the + menu only trims its right padding when the scrollbar takes width, so overlay scrollbars keep even sides", () => {
  assert.match(readSrc("components/assistant-ui/plus-menu-parts.tsx"), /"data-scrollbar-space",\s*viewport\.offsetWidth > viewport\.clientWidth,/);
  assert.match(readSrc("index.css"), /composer-plus-menu\[data-slot\]\[data-scrollable\]\[data-scrollbar-space\] > \[data-slot="dropdown-menu-viewport"\] \{\s*padding-right:/);
});

test("Connected apps and the skill list are menu entries: ordered and pinned like rows, drawn as their own section", async () => {
  const store = await import("../src/features/chat/stores/plus-menu-prefs-store.ts");
  assert.deepEqual(store.PLUS_MENU_ORDER.slice(-2), ["connectedApps", "skillList"]);
  assert.deepEqual(store.plusRowSegments(["memory", "connectedApps", "compareChat", "exportChat", "skillList"]), [
    { section: false, keys: ["memory"] },
    { section: true, keys: ["connectedApps"] },
    { section: false, keys: ["compareChat", "exportChat"] },
    { section: true, keys: ["skillList"] },
  ]);
  for (const file of ["components/assistant-ui/thread.tsx", "features/chat/shared-composer.tsx"]) {
    const src = readSrc(file);
    assert.match(src, /\(!!query \|\| plusPins\[key as PlusMenuItemId\] !== false\) &&\s*\(key === "connectedApps" \? connectors != null : skillMatches\.length > 0 \|\| addSkillShown\);/, file);
    assert.match(src, /PLUS_MENU_SECTIONS\.has\(key\) \? sectionShown\(key\) :/, file);
    assert.match(src, /<PlusAddSkillRow onAdd=\{\(\) => afterPlusPanelCloses\(\(\) => openAppsPage\(\{ add: true, tab: "skills" \}\)\)\} \/>/, file);
  }
  const settings = readSrc("features/settings/tabs/chat-tab.tsx");
  assert.match(settings, /id: "connectedApps",\s*labelKey: "settings\.chat\.menu\.connectedApps",/);
  assert.match(settings, /id: "skillList",\s*labelKey: "settings\.chat\.menu\.skillList",/);
});

test("the Chat menu list has roomy padding, and a heading being renamed is a field", () => {
  const src = readSrc("features/settings/components/chat-menu-order-list.tsx");
  assert.match(src, /className="flex flex-col rounded-2xl border border-border\/70 p-2\.5"/);
  assert.match(src, /className="-ml-1 min-w-0 flex-1 rounded-md bg-transparent px-3 py-1\.5 font-medium/);
  assert.match(src, /className="ml-2 flex size-4 items-center justify-center/);
});

test("the + menu's scrollbar thumb is 8px wide and sits 10px in from the edge", () => {
  const css = readSrc("index.css");
  assert.match(css, /\[data-slot="dropdown-menu-viewport"\]::-webkit-scrollbar \{\s*width: 19px;/);
  assert.match(css, /border-width: 0 10px 0 1px;\s*\/\*[^*]*\*\/\s*border-radius: 5px 14px 14px 5px \/ 4px;/);
});

test("the normal chat + menu flushes assistant-ui tap state synchronously on draft restore and skill/prompt inserts", () => {
  const thread = readSrc("components/assistant-ui/thread.tsx");
  const menuStart = thread.indexOf("const [plusOpen, setPlusOpen] = useState(false);");
  assert.ok(menuStart > 0);
  const menuEnd = thread.indexOf("<PromptStorageDialog", menuStart);
  assert.ok(menuEnd > menuStart);
  const menu = thread.slice(menuStart, menuEnd);
  assert.match(
    menu,
    /const\s+setPlusText\s*=\s*\(next:\s*string\)\s*=>\s*flushResourcesSync\(\(\)\s*=>\s*aui\.composer\(\)\.setText\(next\)\)/,
  );
  assert.match(menu, /usePlusMenuSearch\(\s*plusOpen,\s*plusText,\s*setPlusText,/);
  assert.match(menu, /<PlusSkillRows\s+skills=\{skillMatches\}\s+inputRef=\{inputRef\}\s+setText=\{setPlusText\}\s+pasting=\{search\.pasting\}\s*\/>/);
  assert.match(menu, /insertSavedPrompt\(inputRef\.current,\s*p\.text,\s*setPlusText\)/);
});
