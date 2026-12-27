// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** What the model is told in every chat of this project, one click away: what you wrote, the folder's own file, the memory. */

import "@/i18n/en/surfaces";
import { Brain02Icon, Note01Icon } from "@hugeicons/core-free-icons";
import { type ReactElement, useEffect, useState } from "react";
import { useT } from "@/i18n";
import { getChatAgentsMd } from "../api/chat-api";
import { useChatProjects } from "../hooks/use-chat-projects";
import { openProjectInstructions, openProjectSettings } from "../stores/project-settings-dialog-store";
import type { ProjectRecord } from "../types";
import { openProjectFile, useFilesProjectId, useFilesProjectTurns } from "./chat-files-menu";
import { SummaryRow, SummarySection, afterClose, summaryGlyph } from "./chat-summary";
import { openMemorySettings, useLearnedMemory } from "./project-memory";

export function ProjectSection({ onClose }: { onClose: () => void }): ReactElement | null {
  const projectId = useFilesProjectId();
  const { projects } = useChatProjects();
  const project = projects.find(({ id }) => id === projectId);
  return project ? <Rows key={project.id} project={project} onClose={onClose} /> : null;
}

function Rows({ project, onClose }: { project: ProjectRecord; onClose: () => void }): ReactElement {
  const t = useT();
  const turns = useFilesProjectTurns();
  const [memory] = useLearnedMemory(project.id);
  const [file, setFile] = useState("");
  // The model can write that file itself, so it is asked for again after every answer.
  // biome-ignore lint/correctness/useExhaustiveDependencies: turns
  useEffect(() => {
    let gone = false;
    getChatAgentsMd(project.id).then(
      (found) => !gone && setFile(found.folder_file ?? ""),
      () => undefined,
    );
    return () => {
      gone = true;
    };
  }, [project.id, turns]);

  const written = project.instructions?.trim().split("\n")[0];
  const off = project.memoryMode === "off" || memory?.enabled === false;
  const facts = Object.keys(memory?.entries ?? {}).length;
  return (
    <SummarySection id="project" label={project.name}>
      <SummaryRow
        data="instructions"
        icon={summaryGlyph(Note01Icon)}
        label={t("chatFiles.summary.instructions")}
        meta={written || t("chatFiles.summary.add")}
        onClick={() => afterClose(onClose, () => openProjectInstructions(project.id))}
      />
      {file ? (
        <SummaryRow
          data="folder-file"
          icon={summaryGlyph(Note01Icon)}
          label={file}
          onClick={() => afterClose(onClose, () => void openProjectFile(project.id, file))}
        />
      ) : null}
      <SummaryRow
        data="memory"
        icon={summaryGlyph(Brain02Icon)}
        label={t("chatFiles.summary.memory")}
        meta={off ? t("chatFiles.summary.toolsOff") : facts || undefined}
        onClick={() =>
          afterClose(onClose, () =>
            project.memoryMode === "off" ? openProjectSettings(project.id) : openMemorySettings(project.id),
          )
        }
      />
    </SummarySection>
  );
}
