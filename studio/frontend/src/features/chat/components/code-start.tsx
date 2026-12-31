// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { FolderSearchIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import type { ReactElement } from "react";
import { BleepMascot } from "@/components/bleep-mascot";
import { Button } from "@/components/ui/button";
import { CloneRepository } from "@/features/github/clone-repository";
import { useT } from "@/i18n";
import { ProjectIcon } from "@/lib/project-icon";
import { sortProjectsByActivity, useChatProjects } from "../hooks/use-chat-projects";
import { isCodeProject } from "../stores/workspace-mode-store";
import { projectForFolder, useStartInProject } from "./folder-chooser";
import { useCanChooseFolder, useFolderChoice } from "./working-folder-picker";

const RECENT_FOLDERS = 5;

/** The Code side before a folder is open: nothing can run until there is one to stay inside. */
export function CodeStart(): ReactElement {
  const t = useT();
  const { projects } = useChatProjects();
  const canChoose = useCanChooseFolder();
  const start = useStartInProject();
  const { picking, change, browser } = useFolderChoice({
    onChange: async (selection) => {
      if (selection) await start((await projectForFolder(selection)).id);
    },
  });
  const recent = sortProjectsByActivity(projects.filter(isCodeProject)).slice(0, RECENT_FOLDERS);

  return (
    <div
      data-code-start=""
      className="mx-auto flex w-full max-w-[calc(440px*var(--ui-space-scale,1))] flex-col items-center px-4 text-center"
    >
      <BleepMascot state="work" className="size-[calc(104px*var(--ui-space-scale,1))]" />
      <h1 className="mt-3 font-heading font-medium text-2xl tracking-[-0.02em]">
        {t("chatComposer.codeStart.title")}
      </h1>
      <p className="mt-2 text-balance text-muted-foreground text-sm">
        {t("chatComposer.codeStart.about")}
      </p>
      {canChoose ? (
        <div className="mt-5 flex flex-wrap justify-center gap-2">
          <Button type="button" className="rounded-md px-5" disabled={picking} onClick={() => void change(true)}>
            <HugeiconsIcon icon={FolderSearchIcon} strokeWidth={1.9} className="size-4" />
            {t("chatComposer.codeStart.openFolder")}
          </Button>
          <CloneRepository onOpen={start} />
        </div>
      ) : (
        <p className="mt-5 text-muted-foreground text-sm">
          {t("chatComposer.codeStart.ownerOnly")}
        </p>
      )}
      {recent.length > 0 ? (
        <ul className="mt-6 flex w-full flex-col gap-0.5 text-start" aria-label={t("chatComposer.codeStart.recent")}>
          {recent.map((project) => (
            <li key={project.id}>
              <button
                type="button"
                onClick={() => void start(project.id)}
                className="flex w-full cursor-pointer items-center gap-2.5 rounded-[10px] px-3 py-2 text-sm transition-colors hover:bg-wash-5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                <HugeiconsIcon icon={ProjectIcon} strokeWidth={1.75} className="size-4 shrink-0 text-muted-foreground" />
                <span className="shrink-0 font-medium">{project.name}</span>
                <span dir="ltr" className="min-w-0 flex-1 truncate text-end text-muted-foreground text-xs">
                  {project.workingFolderDisplay ?? project.workingFolder}
                </span>
              </button>
            </li>
          ))}
        </ul>
      ) : null}
      {browser}
    </div>
  );
}
