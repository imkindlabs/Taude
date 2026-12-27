// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** Over the message box: what a chat left running behind its answers, and the websites that came of it. */

import "@/i18n/en/surfaces";
import { useAuiState } from "@assistant-ui/react";
import { ComputerTerminal01Icon, Globe02Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type FC, useCallback, useEffect, useRef, useState } from "react";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { type BuiltWebsite, openBuiltWebsite, refreshBuiltWebsites } from "@/features/browser";
import { type StillRunning, formatTaskDuration, stillRunning } from "@/features/chat";
import { useT } from "@/i18n";
import { StopTaskButton } from "./background-task-panel";

const NOTHING: StillRunning = { tasks: [], sites: [] };
const LOOK_AGAIN_MS = 5000;

/** Asked when an answer ends or the window comes back, and then only for as long as something runs. */
function useStillRunning(threadId: string | null | undefined, answering: boolean) {
  const [now, setNow] = useState(NOTHING);
  const [tick, setTick] = useState(0);
  const again = useCallback(() => setTick((value) => value + 1), []);
  const busy = now.tasks.length > 0;

  // biome-ignore lint/correctness/useExhaustiveDependencies: a tick asks again
  useEffect(() => {
    if (!threadId || answering) return;
    let gone = false;
    const look = () => {
      if (document.hidden) return;
      stillRunning(threadId).then((found) => !gone && setNow(found), () => undefined);
    };
    look();
    const timer = busy ? setInterval(look, LOOK_AGAIN_MS) : undefined;
    document.addEventListener("visibilitychange", look);
    return () => {
      gone = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", look);
    };
  }, [threadId, answering, busy, tick]);

  return { ...now, again };
}

/** The pages of `sites` beside the chat load again after an answer that changed files. */
function useFreshPages(sites: readonly BuiltWebsite[], answering: boolean) {
  const changed = useAuiState(({ thread }) => {
    const last = thread.messages.at(-1);
    return last?.role === "assistant" && last.content.some((part) => part.type === "tool-call" && part.toolName === "edit_file");
  });
  const before = useRef(answering);
  useEffect(() => {
    if (before.current && !answering && changed) refreshBuiltWebsites(sites);
    before.current = answering;
  }, [answering, changed, sites]);
}

export const StillRunningStrip: FC<{ threadId?: string | null }> = ({ threadId }) => {
  const t = useT();
  const answering = useAuiState(({ thread }) => thread.isRunning);
  const { tasks, sites, again } = useStillRunning(threadId, answering);
  useFreshPages(sites, answering);
  if (answering || tasks.length === 0) return null;
  return (
    <div className="still-running" data-slot="still-running">
      <Popover>
        <PopoverTrigger asChild={true}>
          <button type="button" className="still-running-chip">
            <HugeiconsIcon icon={ComputerTerminal01Icon} strokeWidth={1.75} />
            <span>{t("chatComposer.stillRunning")}</span>
            <span className="still-running-count">{tasks.length}</span>
          </button>
        </PopoverTrigger>
        <PopoverContent side="top" align="start" sideOffset={6} className="still-running-list">
          {tasks.map((task) => (
            <div key={task.id} className="still-running-row">
              <span dir="ltr" className="still-running-command" title={task.command}>
                {task.command.trim().split("\n")[0]}
              </span>
              <span className="still-running-time">{formatTaskDuration(task.elapsedS)}</span>
              <StopTaskButton task={task} onStopped={again} />
            </div>
          ))}
        </PopoverContent>
      </Popover>
      {sites.map((site) => (
        <SiteChip key={site.port} site={site} label={t("chatComposer.openWebsite")} />
      ))}
    </div>
  );
};

const SiteChip: FC<{ site: BuiltWebsite; label: string }> = ({ site, label }) => (
  <button
    type="button"
    className="still-running-chip"
    data-on=""
    title={`${label}: localhost:${site.port}`}
    onClick={() => void openBuiltWebsite(`http://localhost:${site.port}/`)}
  >
    <HugeiconsIcon icon={Globe02Icon} strokeWidth={1.75} />
    <span className="truncate">{site.title || `localhost:${site.port}`}</span>
  </button>
);
