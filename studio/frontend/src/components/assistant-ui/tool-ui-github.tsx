// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import type { ToolCallMessagePartComponent } from "@assistant-ui/react";
import { GithubIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { Fragment, memo } from "react";
import { Button } from "@/components/ui/button";
import { githubCallDetails, githubCallLabel } from "@/features/github/call-label";
import { openGitHubDialog, useGitHub } from "@/features/github/github-store";
import { asksToConnect } from "@/features/github/tool-call";
import { useT } from "@/i18n";
import { ToolFallback } from "./tool-fallback";
import { useToolAwaitingApproval } from "@/features/chat/index";

function GitHubGlyph(props: { className?: string }) {
  return <HugeiconsIcon icon={GithubIcon} strokeWidth={1.75} {...props} />;
}

function ConnectFirst() {
  const t = useT();
  const login = useGitHub((state) => (state.status?.connected ? state.status.login : null));
  return (
    <div className="my-2 flex items-center gap-3 rounded-xl border bg-card p-3 text-sm">
      <GitHubGlyph className="size-5 shrink-0" />
      <span className="min-w-0 flex-1">
        {login
          ? t("github.call.connected", { login })
          : t("github.call.connectFirst")}
      </span>
      {login ? null : (
        <Button type="button" size="sm" onClick={openGitHubDialog}>
          {t("github.connect")}
        </Button>
      )}
    </div>
  );
}

/** One GitHub action, in words: what it does and to which repository, before it is allowed and after it ran. */
const GitHubToolUIImpl: ToolCallMessagePartComponent = ({ toolCallId, toolName, args, result, status }) => {
  const t = useT();
  const awaitingApproval = useToolAwaitingApproval(toolCallId);
  const call = (args ?? {}) as Record<string, unknown>;
  // Not while the arguments still arrive: an action may follow. An error means an account was connected already.
  if (result !== undefined && asksToConnect(call) && !String(result).startsWith("Error")) return <ConnectFirst />;
  const details = githubCallDetails(call, t);
  return (
    <ToolFallback.Root
      data-chat-tool-call={toolCallId}
      defaultOpen={status?.type === "running"}
      awaitingApproval={awaitingApproval}
    >
      <ToolFallback.Trigger toolName={toolName} title={githubCallLabel(call, t)} unapprovedName={githubCallLabel(call, t)} status={status} icon={GitHubGlyph} />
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
