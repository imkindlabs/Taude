// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";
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
  tunnel: { state: "on" | "starting" | "off"; error: string | null; fetching?: boolean };
  computer: string;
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

const PROBLEMS: Record<string, string> = {
  no_network: "This computer isn't on a network. Connect it to Wi-Fi first.",
  bind_failed: "Another program is using Bleep's ports. Close it and try again.",
  listener_start_failed: "The connection could not open. Turn it off and on again.",
  server_starting: "Bleep is still starting. Try again in a moment.",
  no_tunnel_program: "The tunnel program could not be downloaded. Check your internet; Bleep keeps trying.",
  tunnel_failed: "The tunnel could not open. Check your internet; Bleep keeps trying.",
  tunnel_lost: "The tunnel closed. Bleep is opening it again.",
  tunnel_busy: "Cloudflare gives this network no more tunnels for now. Bleep tries again in 15 minutes.",
};

export const problemText = (code: string | null): string | null => (code ? (PROBLEMS[code] ?? code) : null);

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
export const switchLine = (change: { on?: boolean; away?: boolean }) => call<LineStatus>("", "PUT", change);
export const newCode = (level: Level) => call<LinkCode>("/code", "POST", { level });
export const newComputerCode = () => call<LinkCode>("/code", "POST", { level: "all" });
export const codeState = (linkedBefore: number) => call<CodeState>(`/code?linkedBefore=${linkedBefore}`);
export const closeCode = () => call<null>("/code", "DELETE");
export const changeDevice = (id: string, change: { name?: string; level?: Level }) =>
  call<LinkedDevice>(`/${encodeURIComponent(id)}`, "PATCH", change);
export const removeDevice = (id: string) => call<null>(`/${encodeURIComponent(id)}`, "DELETE");
