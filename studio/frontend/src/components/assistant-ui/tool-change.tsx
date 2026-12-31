// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { type ReactNode, Suspense, lazy } from "react";

const load = () => import("@/components/diff-view").then((module) => ({ default: module.DiffView }));
const DiffView = lazy(load);

/** Called while a change is still being written, so that it is drawn at once when it is complete. */
export function prepareToolChange(): void {
  void load().catch(() => undefined);
}

const BOX = "max-h-80 overflow-auto rounded-md bg-muted/50 text-xs";

/** What a file step wants to write, or wrote: lines in green and red instead of the call as it was sent. */
export function ToolChange({ path, diff }: { path: string; diff: string }): ReactNode {
  return (
    <div data-slot="tool-change" className="flex flex-col gap-1.5">
      <div dir="ltr" className="break-all font-mono text-xs text-muted-foreground">
        {path}
      </div>
      <div className={BOX}>
        <Suspense fallback={<pre className="whitespace-pre-wrap px-3 py-2">{diff.split("\n").slice(3).join("\n")}</pre>}>
          <DiffView diff={diff} name={path} wrap={true} className="py-0" />
        </Suspense>
      </div>
    </div>
  );
}

/** The text of a file while the model is still writing it. */
export function ToolDraft({ text }: { text: string }): ReactNode {
  return (
    <div dir="ltr" data-slot="tool-draft" className={BOX}>
      <pre className="whitespace-pre-wrap px-3 py-2 [overflow-wrap:anywhere]">{text}</pre>
    </div>
  );
}
