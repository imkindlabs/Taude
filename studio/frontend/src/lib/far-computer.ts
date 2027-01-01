// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/**
 * The window can show another computer: every request then goes through this one to that one. What the
 * browser keeps (drafts, choices, half a queue) belongs to the computer it was made on, so while the
 * window is away it reads and writes under names of its own. Imported before anything that reads them.
 */

export interface FarComputer {
  id: string;
  name: string;
}

const CHOICE_KEY = "taude.computer";
const HERE = "here";
const SIGN_IN_PAGES = /^\/(login|signup|change-password)(\/|$)/;

/** Who is signed in, and how the window itself looks and behaves: the same wherever the work happens. */
const SHARED = new Set([
  CHOICE_KEY,
  "taude.server-port",
  "theme",
  "palette",
  "sidebar_pinned",
  "sidebar_width",
  "chat_settings_width",
  "chat_activity_width",
  "taude_activity_column",
  "unsloth.browser-account.v1",
  "unsloth.browser-account.fence.v1",
  "unsloth.auth-login-mode.v1",
  "unsloth_appearance_customization",
  "unsloth_browser_prefs",
  "unsloth_diff_view",
  "unsloth_holiday",
  "unsloth_interface_scale",
  "unsloth_keyboard_shortcuts",
  "unsloth_locale",
  "unsloth_model_picker_size",
  "unsloth_panel_prefs",
  "unsloth_run_settings_popover_width",
  "unsloth_server_user_stopped",
  "unsloth_settings_active_tab",
  "unsloth_sidebar_navigate_open",
  "unsloth_software_compositing",
  "unsloth_spellcheck",
  "unsloth_static_glass",
  "unsloth_system_languages",
  "unsloth_temperature_unit",
  "unsloth_time_format",
  "unsloth_time_zone",
  "unsloth_trusted_link_hosts_v1",
  "unsloth_window_material",
]);
const SHARED_PREFIXES = [
  "unsloth_auth_",
  "unsloth_web_update_dismissed",
  "unsloth_model_picker_intro_dismissed:",
  "unsloth_plus_menu_intro_dismissed:",
  "unsloth_side_panel_intro_dismissed:",
  "unsloth_plus_menu_hint:",
];

export const isShared = (key: string): boolean =>
  SHARED.has(key) || SHARED_PREFIXES.some((prefix) => key.startsWith(prefix));

export const scopePrefix = (id: string): string => `far:${id}:`;

function parse(raw: string | null): FarComputer | null {
  if (!raw || raw === HERE) return null;
  try {
    const told = JSON.parse(raw) as Partial<FarComputer>;
    return typeof told.id === "string" && /^[0-9a-f]{16}$/.test(told.id)
      ? { id: told.id, name: typeof told.name === "string" ? told.name : "" }
      : null;
  } catch {
    return null;
  }
}

/** This tab's own choice first, then the one made last. */
export function readChoice(
  session: Pick<Storage, "getItem">,
  local: Pick<Storage, "getItem">,
): FarComputer | null {
  return parse(session.getItem(CHOICE_KEY) ?? local.getItem(CHOICE_KEY));
}

/** Gives every name that is not shared a prefix, and shows only the names that have it. */
export function scopeStorage(proto: Storage, prefix: string): void {
  const length = Object.getOwnPropertyDescriptor(proto, "length")?.get;
  const { getItem, setItem, removeItem, key } = proto;
  if (!length) return;
  const inside = (name: string) => (isShared(name) ? name : prefix + name);
  const visible = (store: Storage): string[] => {
    const names: string[] = [];
    for (let i = 0; i < (length.call(store) as number); i++) {
      const name = key.call(store, i);
      if (name === null) continue;
      if (name.startsWith(prefix)) names.push(name.slice(prefix.length));
      else if (isShared(name)) names.push(name);
    }
    return names;
  };
  const define = (name: string, value: PropertyDescriptor) =>
    Object.defineProperty(proto, name, { configurable: true, enumerable: true, ...value });
  define("getItem", { value(this: Storage, name: string) { return getItem.call(this, inside(String(name))); } });
  define("setItem", { value(this: Storage, name: string, value: string) { setItem.call(this, inside(String(name)), value); } });
  define("removeItem", { value(this: Storage, name: string) { removeItem.call(this, inside(String(name))); } });
  define("key", { value(this: Storage, index: number) { return visible(this)[index] ?? null; } });
  define("clear", { value(this: Storage) { for (const name of visible(this)) removeItem.call(this, inside(name)); } });
  define("length", { get(this: Storage) { return visible(this).length; } });
}

/** What another window changed, under the name this window knows it by; null when it is none of ours. */
export function heardAs(key: string | null, prefix: string): string | null | undefined {
  if (key === null || isShared(key)) return key;
  return key.startsWith(prefix) ? key.slice(prefix.length) : undefined;
}

function scopeWindow(win: Window & typeof globalThis, prefix: string): void {
  scopeStorage(win.Storage.prototype, prefix);
  win.addEventListener(
    "storage",
    (event) => {
      const key = heardAs(event.key, prefix);
      if (key === event.key) return;
      event.stopImmediatePropagation();
      if (key === undefined) return;
      win.dispatchEvent(
        new StorageEvent("storage", {
          key, oldValue: event.oldValue, newValue: event.newValue, url: event.url, storageArea: event.storageArea,
        }),
      );
    },
    true,
  );
  const databases = win.IDBFactory?.prototype;
  if (databases) {
    const { open, deleteDatabase } = databases;
    databases.open = function (name: string, version?: number) {
      return version === undefined ? open.call(this, prefix + name) : open.call(this, prefix + name, version);
    };
    databases.deleteDatabase = function (name: string) {
      return deleteDatabase.call(this, prefix + name);
    };
  }
  const Channel = win.BroadcastChannel;
  if (Channel) {
    win.BroadcastChannel = class extends Channel {
      constructor(name: string) {
        super(prefix + name);
      }
    };
  }
}

function start(): FarComputer | null {
  if (typeof window === "undefined" || !window.localStorage) return null;
  try {
    // Signing in is about this computer.
    if (SIGN_IN_PAGES.test(window.location.pathname)) {
      window.localStorage.removeItem(CHOICE_KEY);
      window.sessionStorage.removeItem(CHOICE_KEY);
      return null;
    }
    const chosen = readChoice(window.sessionStorage, window.localStorage);
    if (chosen) scopeWindow(window, scopePrefix(chosen.id));
    return chosen;
  } catch {
    return null; // No storage, so no choice was kept either.
  }
}

/** The computer this window works on, or null when it is this one. Fixed until the window loads again. */
export const farComputer: FarComputer | null = start();

/** Work on *computer*, or on this one again. The window starts afresh, so nothing of the old one stays. */
export function workOn(computer: FarComputer | null): void {
  const choice = computer ? JSON.stringify({ id: computer.id, name: computer.name }) : HERE;
  window.sessionStorage.setItem(CHOICE_KEY, choice);
  window.localStorage.setItem(CHOICE_KEY, choice);
  window.location.replace("/");
}

/** This window keeps its computer, wherever another window goes next. */
export function stayOnThisComputer(): void {
  try {
    window.sessionStorage.setItem(CHOICE_KEY, farComputer ? JSON.stringify(farComputer) : HERE);
  } catch {
    // Without storage no other window's choice reaches this one either.
  }
}

/** Everything the browser kept for a computer that is gone from the list. */
export function forgetKept(id: string): void {
  const prefix = scopePrefix(id);
  for (const store of [window.localStorage, window.sessionStorage]) {
    const names = Array.from({ length: store.length }, (_, i) => store.key(i));
    for (const name of names) if (name?.startsWith(prefix)) store.removeItem(name);
  }
  void window.indexedDB.databases?.().then((all) => {
    for (const { name } of all) if (name?.startsWith(prefix)) window.indexedDB.deleteDatabase(name);
  });
}
