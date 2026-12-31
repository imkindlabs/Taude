// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { authFetch } from "@/features/auth";
import { readFastApiError } from "@/lib/format-fastapi-error";

const ROUTE = "/api/settings/web-search";

export type WebSearchServiceId = "free" | "tavily" | "exa" | "brave" | "searxng";

export interface WebSearchSettings {
  service: WebSearchServiceId;
  fallback: boolean;
  searxngUrl: string;
  keySaved: Partial<Record<WebSearchServiceId, boolean>>;
}

export interface WebSearchTest {
  ok: boolean;
  message: string;
  milliseconds: number;
}

interface ApiSettings {
  service: WebSearchServiceId;
  fallback: boolean;
  // biome-ignore lint/style/useNamingConvention: API schema
  searxng_url: string;
  // biome-ignore lint/style/useNamingConvention: API schema
  services: { id: WebSearchServiceId; key_saved: boolean }[];
}

async function send<T>(path: string, method: string, body?: object): Promise<T> {
  const response = await authFetch(ROUTE + path, {
    method,
    ...(body
      ? { headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }
      : {}),
  });
  if (!response.ok) throw new Error(await readFastApiError(response));
  return (await response.json()) as T;
}

function fromApi(body: ApiSettings): WebSearchSettings {
  return {
    service: body.service,
    fallback: body.fallback,
    searxngUrl: body.searxng_url,
    keySaved: Object.fromEntries(body.services.map((service) => [service.id, service.key_saved])),
  };
}

export const loadWebSearch = async () => fromApi(await send<ApiSettings>("", "GET"));

export const saveWebSearch = async (changes: {
  service?: WebSearchServiceId;
  fallback?: boolean;
  // biome-ignore lint/style/useNamingConvention: API schema
  searxng_url?: string;
}) => fromApi(await send<ApiSettings>("", "PUT", changes));

export const saveWebSearchKey = async (service: WebSearchServiceId, key: string) =>
  fromApi(await send<ApiSettings>(`/keys/${service}`, "PUT", { key }));

export const removeWebSearchKey = async (service: WebSearchServiceId) =>
  fromApi(await send<ApiSettings>(`/keys/${service}`, "DELETE"));

export const testWebSearch = (service: WebSearchServiceId, typed: { key?: string; searxng_url?: string }) =>
  send<WebSearchTest>("/test", "POST", { service, ...typed });
