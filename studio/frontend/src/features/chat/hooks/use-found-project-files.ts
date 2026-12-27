// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect, useState } from "react";
import { searchProjectFiles } from "../api/chat-api";
import { useFilesProject } from "../stores/files-project-store";

const SEARCH_DELAY_MS = 120;
const MOST_FILES = 50;

export type FoundProjectFiles = { projectId: string; query: string; paths: string[] };

const samePlace = (found: FoundProjectFiles | null, projectId: string | null, query: string) =>
  found !== null && found.projectId === projectId && found.query === query;

/** The files of the open chat's project whose path matches; asked from the server, which knows what to leave out. */
export function useFoundProjectFiles(enabled: boolean, text: string): { found: FoundProjectFiles | null; looking: boolean } {
  const projectId = useFilesProject((state) => state.projectId);
  const query = text.trim();
  const [found, setFound] = useState<FoundProjectFiles | null>(null);
  const wanted = enabled && projectId !== null && query !== "";
  useEffect(() => {
    if (!(wanted && projectId)) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      searchProjectFiles(projectId, query, controller.signal, MOST_FILES)
        .then(({ results }) => results.map(({ path }) => path))
        .catch(() => [])
        .then((paths) => {
          if (!controller.signal.aborted) setFound({ projectId, query, paths });
        });
    }, SEARCH_DELAY_MS);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [wanted, projectId, query]);
  // While the next answer is on its way the last one stays, so the list does not blink with every letter.
  return {
    found: wanted && found?.projectId === projectId ? found : null,
    looking: wanted && !samePlace(found, projectId, query),
  };
}
