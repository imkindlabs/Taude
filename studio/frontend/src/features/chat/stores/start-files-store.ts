// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect } from "react";
import { create } from "zustand";
import { type StartFile, listStartFiles } from "../api/start-files-api";

export const useStartFiles = create<{ files: Record<string, StartFile> }>(() => ({ files: {} }));

export async function refreshStartFiles(): Promise<void> {
  // Only the owner may ask, and a server that is not up yet is asked again soon.
  const files = await listStartFiles().catch(() => null);
  if (files) useStartFiles.setState({ files });
}

export function nextCheckMs(file: StartFile | undefined): number | null {
  if (!file) return null;
  return file.state === "starting" ? 1_000 : 5_000;
}

/** The connection's start file, kept current while something on screen shows it. Without one, it asks once. */
export function useStartFile(providerId: string | null | undefined): StartFile | undefined {
  const file = useStartFiles((state) => (providerId ? state.files[providerId] : undefined));
  const every = nextCheckMs(file);
  useEffect(() => {
    if (providerId) void refreshStartFiles();
  }, [providerId]);
  useEffect(() => {
    if (every === null) return;
    const timer = setInterval(() => {
      if (!document.hidden) void refreshStartFiles();
    }, every);
    return () => clearInterval(timer);
  }, [every]);
  return file;
}
