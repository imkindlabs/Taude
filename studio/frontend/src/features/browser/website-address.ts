// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export type BuiltWebsite = { port: number; title: string };

export function readWebsites(raw: unknown): BuiltWebsite[] {
  const sites = (raw as { sites?: unknown })?.sites;
  if (!Array.isArray(sites)) return [];
  return sites
    .map((site) => ({ port: Number(site?.port), title: String(site?.title ?? "") }))
    .filter(({ port }) => Number.isInteger(port) && port > 0 && port < 65536);
}

/** The address that works for a locked website too: it answers this computer on "localhost" only. */
export function builtAddress(url: string, sites: readonly BuiltWebsite[]): string | null {
  const page = new URL(url);
  const port = Number(page.port || 80);
  if (page.protocol !== "http:" || !sites.some((site) => site.port === port)) return null;
  page.hostname = "localhost";
  return page.href;
}
