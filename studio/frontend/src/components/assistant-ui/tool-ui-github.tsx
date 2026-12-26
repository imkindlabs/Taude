// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { ToolCallMessagePartComponent } from "@assistant-ui/react";
import { GithubIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { Fragment, memo } from "react";
import { githubCallDetails, githubCallLabel } from "@/features/github/call-label";
import { ToolFallback } from "./tool-fallback";
import { useToolAwaitingApproval } from "@/features/chat/index";

function GitHubGlyph(props: { className?: string }) {
  return <HugeiconsIcon icon={GithubIcon} strokeWidth={1.75} {...props} />;
}

/** One GitHub action, in words: what it does and to which repository, before it is allowed and after it ran. */
const GitHubToolUIImpl: ToolCallMessagePartComponent = ({ toolCallId, toolName, args, result, status }) => {
  const awaitingApproval = useToolAwaitingApproval(toolCallId);
  const call = (args ?? {}) as Record<string, unknown>;
  const details = githubCallDetails(call);
  return (
    <ToolFallback.Root
      data-chat-tool-call={toolCallId}
      defaultOpen={status?.type === "running"}
      awaitingApproval={awaitingApproval}
    >
      <ToolFallback.Trigger toolName={toolName} title={githubCallLabel(call)} status={status} icon={GitHubGlyph} />
      <ToolFallback.Content>
        <ToolFallback.Error status={status} />
        {details.length > 0 ? (
          <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1 text-sm">
            {details.map(({ label, value }) => (
              <Fragment key={label}>
                <dt className="text-muted-foreground">{label}</dt>
                <dd className="whitespace-pre-wrap break-words">{value}</dd>
              </Fragment>
            ))}
          </dl>
        ) : null}
        {result !== undefined ? <ToolFallback.Result result={result} /> : null}
      </ToolFallback.Content>
    </ToolFallback.Root>
  );
};

export const GitHubToolUI = memo(GitHubToolUIImpl) as unknown as ToolCallMessagePartComponent;
