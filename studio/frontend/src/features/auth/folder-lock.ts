// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect } from "react";
import { create } from "zustand";
import { readFastApiError } from "@/lib/format-fastapi-error";
import { authFetch } from "./api";

const ROUTE = "/api/settings/folder-lock";

interface FolderLock {
  /** Taken as on until the server says otherwise: the server enforces it either way. */
  on: boolean;
  /** Decided by an environment variable, so the switch cannot change it. */
  fixed: boolean;
  asked: boolean;
}

export const useFolderLockStore = create<FolderLock>(() => ({ on: true, fixed: false, asked: false }));

async function readAnswer(response: Response): Promise<void> {
  if (!response.ok) throw new Error(await readFastApiError(response));
  // biome-ignore lint/style/useNamingConvention: API schema
  const body = (await response.json()) as { on: boolean; locked_by_environment: boolean };
  useFolderLockStore.setState({ on: body.on !== false, fixed: body.locked_by_environment });
}

async function loadFolderLock(): Promise<void> {
  if (useFolderLockStore.getState().asked) return;
  useFolderLockStore.setState({ asked: true });
  try {
    await readAnswer(await authFetch(ROUTE));
  } catch {
    // Not the owner, or not reachable: it stays shown as on, and is asked again next time.
    useFolderLockStore.setState({ asked: false });
  }
}

export async function setFolderLock(on: boolean): Promise<void> {
  await readAnswer(
    await authFetch(ROUTE, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ on }),
    }),
  );
}

export function useFolderLock(): boolean {
  useEffect(() => void loadFolderLock(), []);
  return useFolderLockStore((state) => state.on);
}
