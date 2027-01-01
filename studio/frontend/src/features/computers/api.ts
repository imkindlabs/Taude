// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";

/** *asleep*: over SSH and not connected at the moment, which looking at it does not change. */
export type ComputerState = "here" | "asleep" | "sign_in" | "unreachable" | "not_linked" | "gone";

/** What the Taude there is to this one. */
export type Age = "older" | "newer" | "same";

export interface Computer {
  id: string;
  name: string;
  platform: string;
  ssh: { host: string } | null;
  createdAt: number;
  lastSeenAt: number | null;
}

export interface NearFound {
  id: string;
  name: string;
  platform: string;
}

/** Somebody who asks to use this computer. */
export interface NearGuest {
  session: string;
  name: string;
  platform: string;
  kind: "computer" | "phone";
  number: string;
  state: "shown" | "allowed" | "refused" | "done";
}

/** The one this computer asked. */
export interface NearHost {
  id: string;
  name: string;
  number: string;
  state: "asking" | "waiting" | "allowed" | "done" | "refused" | "busy" | "gone" | "wrong" | "bad";
  same: boolean;
  computer: string | null;
}

export interface Near {
  open: boolean;
  name: string;
  problem: string | null;
  found: NearFound[];
  guest: NearGuest | null;
  host: NearHost | null;
}

export interface SshQuestion {
  id: number;
  kind: "user" | "host" | "phrase" | "password" | "code" | "setup";
  where?: string;
  value?: string;
  wrong?: boolean;
  key?: boolean;
  file?: string;
  fingerprint?: string;
  type?: string;
  text?: string;
  prompts?: { text: string; hidden: boolean }[];
  system?: string;
  gpu?: string;
  freeGb?: number;
}

export interface SshSession {
  host: string;
  state: "connecting" | "question" | "looking" | "setup" | "opening" | "done" | "failed";
  question: SshQuestion | null;
  problem: { code: string; text: string } | null;
  steps: { id: string; state: "next" | "now" | "done"; detail: string }[];
  computer: string | null;
}

export interface SshPlaces {
  available: boolean;
  /** The names in this computer's own SSH settings. */
  hosts: { host: string; where: string }[];
  session: SshSession | null;
}

export interface SshAnswer {
  question: number;
  yes?: boolean;
  value?: string;
  values?: string[];
  key?: boolean;
}

/** Carries the short code the window has words for. */
export class ComputerError extends Error {}

export async function call<T>(path = "", method = "GET", body?: object, signal?: AbortSignal): Promise<T> {
  const response = await authFetch(`/api/computers${path}`, {
    method,
    signal,
    ...(body ? { headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) } : {}),
  });
  const payload = response.status === 204 ? null : await response.json().catch(() => null);
  if (!response.ok) {
    const said = (payload as { detail?: unknown } | null)?.detail;
    throw new ComputerError(typeof said === "string" ? said : "failed");
  }
  return payload as T;
}

const at = (id: string) => `/${encodeURIComponent(id)}`;

export const listComputers = () => call<{ name: string; computers: Computer[] }>();
/** *wake* also connects to one that is reached over SSH, and starts Taude there. */
export const computerState = (id: string, wake = false) =>
  call<{ state: ComputerState; age?: Age | null }>(`${at(id)}/state${wake ? "?wake=true" : ""}`);
export const renameComputer = (id: string, name: string) => call<Computer>(at(id), "PATCH", { name });
export const removeComputer = (id: string) => call<null>(at(id), "DELETE");
/** Copied text: *send* gives that computer what was copied here, *get* fetches what was copied there. */
export const shareClipboard = (id: string, way: "send" | "get") => call<null>(`${at(id)}/clipboard`, "POST", { way });
export const linkComputer = (link: string) => call<Computer>("/link", "POST", { link });
export const linkByAddress = (address: string, code: string) => call<Computer>("/link", "POST", { address, code });

export const lookSsh = () => call<SshPlaces>("/ssh");
/** *update* sends this computer's Taude there again, as the one there is older. */
export const startSsh = (what: { address?: string; computer?: string; update?: boolean }) => call<SshSession>("/ssh", "POST", what);
export const answerSsh = (answer: SshAnswer) => call<SshSession>("/ssh/answer", "POST", answer);
export const stopSsh = () => call<null>("/ssh", "DELETE");

export const lookNear = () => call<Near>("/near");
export const closeNear = () => call<null>("/near", "DELETE");
export const askNear = (id: string) => call<Near>("/near/ask", "POST", { id });
export const sayNearSame = (same: boolean) => call<Near>("/near/same", "POST", { same });
/** *level* is what a phone may do. A computer gets everything or nothing. */
export const allowNear = (session: string, allow: boolean, level?: "watch" | "chat" | "full") =>
  call<Near>("/near/allow", "POST", { session, allow, ...(level ? { level } : {}) });
