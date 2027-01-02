// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";
import { type TranslationKey, translate } from "@/i18n";
import "@/i18n/en/surfaces";
import { formatApiErrorBody } from "@/lib/format-fastapi-error";

export type Level = "watch" | "chat" | "full";

export interface LinkedDevice {
  id: string;
  name: string;
  model: string;
  platform: string;
  /** "all" is another computer, which shows this one's own window. */
  level: Level | "all";
  createdAt: number;
  lastSeenAt: number | null;
  lastRoute: "wifi" | "away" | null;
}

export interface LineStatus {
  on: boolean;
  away: boolean;
  wifi: { state: "on" | "off"; error: string | null; port: number | null; addresses: string[] };
  /** With an error it is "starting": it is tried again by itself. "fetching" is the one download of its program. */
  tunnel: { state: "on" | "starting" | "off"; error: string | null; fetching?: boolean; direct?: boolean };
  computer: string;
  /** Whether copied text is shared. null on a computer without a clipboard. */
  clipboard: boolean | null;
  devices: LinkedDevice[];
}

export interface LinkCode {
  code: string;
  link: string;
  addresses: string[];
  seconds: number;
  linkedBefore: number;
}

export interface CodeState {
  open: boolean;
  linked: { id: string; name: string; model: string }[];
}

const PROBLEMS: Record<string, TranslationKey> = {
  no_network: "computers.devices.problem.network",
  bind_failed: "computers.devices.problem.ports",
  listener_start_failed: "computers.devices.problem.closed",
  server_starting: "computers.devices.problem.starting",
  no_tunnel_program: "computers.devices.problem.program",
  tunnel_failed: "computers.devices.problem.tunnel",
  tunnel_lost: "computers.devices.problem.lost",
  tunnel_busy: "computers.devices.problem.busy",
};

/** In the reader's language. An answer that is not one of ours is shown as it is. */
export function problemText(code: string | null): string | null {
  const key = code ? PROBLEMS[code] : undefined;
  return key ? translate(key) : code;
}

async function call<T>(path = "", method = "GET", body?: object): Promise<T> {
  const response = await authFetch(`/api/linked-devices${path}`, {
    method,
    ...(body ? { headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) } : {}),
  });
  const payload = response.status === 204 ? null : await response.json().catch(() => null);
  if (!response.ok) {
    const said = formatApiErrorBody(payload);
    throw new Error(problemText(said ?? null) ?? `Request failed (${response.status})`);
  }
  return payload as T;
}

export const loadLine = () => call<LineStatus>();
export type LineChange = { on?: boolean; away?: boolean; clipboard?: boolean };
export const switchLine = (change: LineChange) => call<LineStatus>("", "PUT", change);
export const newCode = (level: Level) => call<LinkCode>("/code", "POST", { level });
export const newComputerCode = () => call<LinkCode>("/code", "POST", { level: "all" });
export const codeState = (linkedBefore: number) => call<CodeState>(`/code?linkedBefore=${linkedBefore}`);
export const closeCode = () => call<null>("/code", "DELETE");
export const changeDevice = (id: string, change: { name?: string; level?: Level }) =>
  call<LinkedDevice>(`/${encodeURIComponent(id)}`, "PATCH", change);
export const removeDevice = (id: string) => call<null>(`/${encodeURIComponent(id)}`, "DELETE");
