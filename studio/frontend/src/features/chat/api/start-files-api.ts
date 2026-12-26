// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";
import { formatApiErrorBody } from "@/lib/format-fastapi-error";

export interface StartFile {
  path: string;
  on_open: boolean;
  state: "stopped" | "starting" | "running" | "failed";
  detail: string | null;
}

async function call<T>(path: string, method = "GET", body?: object): Promise<T> {
  const response = await authFetch(`/api/start-files${path}`, {
    method,
    ...(body ? { headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) } : {}),
  });
  if (response.status === 204) return undefined as T;
  const payload = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(formatApiErrorBody(payload) ?? `Request failed (${response.status})`);
  return payload as T;
}

const at = (providerId: string) => `/${encodeURIComponent(providerId)}`;

export const listStartFiles = () => call<Record<string, StartFile>>("");
export const chooseStartFile = (providerId: string, lease: string) =>
  call<StartFile>(at(providerId), "PUT", { native_path_lease: lease });
export const setStartOnOpen = (providerId: string, onOpen: boolean) =>
  call<StartFile>(at(providerId), "PUT", { on_open: onOpen });
export const removeStartFile = (providerId: string) => call<void>(at(providerId), "DELETE");
export const startServer = (providerId: string) => call<StartFile>(`${at(providerId)}/start`, "POST");
export const stopServer = (providerId: string) => call<StartFile>(`${at(providerId)}/stop`, "POST");
