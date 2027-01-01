// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

"use client";

import "@/i18n/en/surfaces";
import { Button } from "@/components/ui/button";
import { AlertDialog } from "@/components/ui/alert-dialog";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { HugeiconsIcon } from "@hugeicons/react";
import { getAuthSessionEpoch } from "@/features/auth";
import { useFullAccessAllowed } from "@/features/auth/account-session";
import { formatBytes } from "@/features/hub";
import { FullAccessConfirmContent } from "@/features/chat/permission-mode-select";
import { hasChatFullAccess, withChatFullAccess } from "@/features/chat/utils/chat-full-access";
import {
  resolveToolConfirmation,
  ToolApprovalGoneError,
} from "@/features/chat/api/chat-api";
import { useChatRuntimeStore } from "@/features/chat/stores/chat-runtime-store";
import { mcpToolFromProvenance } from "@/features/chat/utils/mcp-tool-name";
import { alwaysAllowMcpTool } from "@/features/chat/mcp-tool-permission";
import { alwaysAllowComputerUseApp } from "@/features/computer-use/store";
import { COMPUTER_USE_TOOL, alwaysAllowableApp } from "@/features/computer-use/summary";
import { useT } from "@/i18n";
import { ChevronDownStandardIcon } from "@/lib/chevron-icons";
import { ShieldAlertGlyph } from "@/lib/shield-alert-icon";
import {
  COMPOSER_INPUT_SELECTOR,
  isSurfaceBackgrounded,
  useShortcut,
} from "@/features/settings";
import type {
  ToolCallMessagePartComponent,
  ToolCallMessagePartStatus,
} from "@assistant-ui/react";
import { useCallback, useEffect, useRef, useState } from "react";
import { useChatActive, useChatNavigationStore } from "@/features/chat";
import { useInDetachedChat } from "@/features/chat/runtime-provider";
import { useChatShortcutClaims } from "@/features/chat/side-chat-focus";
import { GITHUB_TOOL_NAME } from "@/features/github/tool-call";
import { AnswerKeys } from "./answer-keys";
import { ANSWER_SETTLE_MS, isOnScreen } from "./answer-line";
import { useAnswerTurn, useEmptyDraft } from "./answer-turn";

export function ToolConfirmationControls({
  toolCallId,
  toolName,
  mcpTool,
  result,
  status,
}: {
  toolCallId?: string;
  toolName: string;
  mcpTool?: string;
  result: unknown;
  status?: ToolCallMessagePartStatus;
}) {
  const confirmation = useChatRuntimeStore((s) =>
    toolCallId &&
    Object.prototype.hasOwnProperty.call(s.toolConfirmations, toolCallId)
      ? s.toolConfirmations[toolCallId]
      : undefined,
  );
  const fullAccessAllowed = useFullAccessAllowed();
  const permissionMode = useChatRuntimeStore((s) =>
    withChatFullAccess(s, s.chatFullAccessGrants, confirmation?.threadId).permissionMode,
  );
  const grantChatFullAccess = useChatRuntimeStore((s) => s.grantChatFullAccess);
  const chatFullAccess = useChatRuntimeStore((s) =>
    fullAccessAllowed && confirmation && !confirmation.imageDisclosure &&
    hasChatFullAccess(s.chatFullAccessGrants, confirmation.threadId, confirmation.runId),
  );
  const allowToolAlways = useChatRuntimeStore((s) => s.allowToolAlways);
  const clearToolConfirmation = useChatRuntimeStore(
    (s) => s.clearToolConfirmation,
  );
  const autoAllowKey = confirmation?.autoAllowKey ?? "";
  const disclosure = confirmation?.imageDisclosure;
  // The server decides when a computer call asks, so only an app can be always allowed.
  const computer = toolName === COMPUTER_USE_TOOL;
  const computerAsk = computer ? confirmation?.computerUse : undefined;
  const alwaysApp = permissionMode === "ask" ? null : alwaysAllowableApp(computerAsk);
  const autoAllowed = useChatRuntimeStore(
    (s) =>
      !disclosure &&
      !computer &&
      toolName !== GITHUB_TOOL_NAME &&
      s.alwaysAllowToolsBySession.get(autoAllowKey)?.get(toolName) === (confirmation?.mcpConnection ?? ""),
  );
  const t = useT();

  const [fullAccessOpen, setFullAccessOpen] = useState(false);
  const [decided, setDecided] = useState(false);
  const [manualPending, setPending] = useState<"allow" | "deny" | null>(null);
  const [manualFailure, setFailure] = useState<"retry" | "gone" | null>(null);
  const rememberedApproval = confirmation?.rememberedApproval;
  const pending = rememberedApproval === "pending" ? "allow" : manualPending;
  const failure = manualFailure ?? (
    pending === null && rememberedApproval !== "pending" ? rememberedApproval ?? null : null
  );
  const failed = failure !== null;

  // A reused card can hold another tool's approval until it redraws; that tool's Always allow must not answer it.
  const awaiting =
    confirmation !== undefined &&
    confirmation.toolName === toolName &&
    result === undefined &&
    status?.type === "running";
  const showControls = awaiting && !decided;

  const resolve = useCallback(
    async (decision: "allow" | "deny", alsoAlways = false, fullAccess = false, alwaysApp = "") => {
      if (!toolCallId || !confirmation) return;
      const epoch = getAuthSessionEpoch();
      const choiceVersion = useChatRuntimeStore.getState().chatPermissionChoiceVersion;
      setPending(decision);
      setFailure(null);
      try {
        const ok = await resolveToolConfirmation(
          confirmation.sessionId,
          confirmation.approvalId,
          decision,
          fullAccess,
        );
        if (ok && getAuthSessionEpoch() === epoch) {
          const sameChoice = useChatRuntimeStore.getState().chatPermissionChoiceVersion === choiceVersion;
          if (fullAccess && confirmation.runId && sameChoice) {
            // Autosave may adopt the first turn while the POST is in flight.
            const current = useChatRuntimeStore.getState().toolConfirmations[toolCallId];
            const target = current?.approvalId === confirmation.approvalId ? current : confirmation;
            grantChatFullAccess({
              runId: confirmation.runId,
              sessionId: confirmation.sessionId,
              threadId: target.threadId,
            });
          }
          // Only after the backend accepted, or a failed press auto-approves.
          if (alsoAlways && autoAllowKey && sameChoice) allowToolAlways(autoAllowKey, toolName, confirmation.mcpConnection);
          if (alsoAlways) void alwaysAllowMcpTool(toolName, mcpTool);
          if (alwaysApp) void alwaysAllowComputerUseApp(alwaysApp).catch(() => undefined);
          setDecided(true);
          clearToolConfirmation(toolCallId);
        } else {
          setFailure("retry");
        }
      } catch (err) {
        setFailure(err instanceof ToolApprovalGoneError ? "gone" : "retry");
      } finally {
        setPending(null);
      }
    },
    [
      toolCallId,
      confirmation,
      clearToolConfirmation,
      allowToolAlways,
      grantChatFullAccess,
      autoAllowKey,
      toolName,
      mcpTool,
    ],
  );

  useEffect(() => {
    if (showControls && (autoAllowed || chatFullAccess) && pending === null && !failed) {
      void resolve("allow", false, !!chatFullAccess);
    }
  }, [showControls, autoAllowed, chatFullAccess, pending, failed, resolve]);

  const chatActive = useChatActive();
  const cardRef = useRef<HTMLDivElement>(null);
  const claimsShortcut = useChatShortcutClaims(cardRef);
  const detached = useInDetachedChat();
  // A sidebar selection handles Escape without consuming it; dismissing it must not deny.
  const selectionActive = useChatNavigationStore((s) => s.selectionActive);
  const answerable =
    !disclosure &&
    chatActive &&
    showControls &&
    pending === null &&
    !((autoAllowed || chatFullAccess) && !failed);
  const holdsKeys = useAnswerTurn(detached ? (confirmation?.threadId ?? "") : "page", answerable);
  const keyboardReady = holdsKeys && !fullAccessOpen && !selectionActive;
  const { empty: draftEmpty, emptyNow } = useEmptyDraft(keyboardReady);
  const readySince = useRef(0);
  useEffect(() => {
    if (keyboardReady && draftEmpty) readySince.current = performance.now();
  }, [keyboardReady, draftEmpty]);
  // Under a dialog the chords must not answer a call the user cannot see.
  const chatUncovered = () =>
    claimsShortcut() && !isSurfaceBackgrounded(COMPOSER_INPUT_SELECTOR);
  // Allowing by accident is worse than pressing twice: a written message keeps its keys, a press right
  // after the question appears doesn't count, and one that is scrolled away is shown first.
  const mayAllow = () => emptyNow() && chatUncovered();
  const allowByKey = (always: boolean) => {
    const now = performance.now();
    if (now - readySince.current < ANSWER_SETTLE_MS) return;
    const card = cardRef.current;
    const view = card?.closest(".aui-thread-viewport");
    if (card && view && !isOnScreen(card.getBoundingClientRect(), view.getBoundingClientRect())) {
      card.scrollIntoView({ block: "center" });
      readySince.current = now;
      return;
    }
    void (always ? resolve("allow", !alwaysApp, false, alwaysApp ?? "") : resolve("allow"));
  };
  useShortcut("approveToolRequest", () => allowByKey(false), {
    enabled: keyboardReady,
    claims: mayAllow,
    skipInTextFields: true,
    // Only for a chord that types nothing: bare Enter still belongs to the message.
    textFieldException: COMPOSER_INPUT_SELECTOR,
  });
  useShortcut("declineToolRequest", () => void resolve("deny"), {
    enabled: keyboardReady,
    claims: chatUncovered,
    skipInTextFields: true,
    // Escape types nothing in the composer; Enter would send.
    textFieldException: COMPOSER_INPUT_SELECTOR,
  });

  const computerReasons = [
    ...(computerAsk?.risks ?? []),
    ...(computerAsk?.apps ?? []).map((app) => t("computerUse.approval.newApp", { app })),
  ];
  const sandboxPaths = disclosure || computer ? undefined : confirmation?.sandboxPaths;
  const sandboxGrants = sandboxPaths
    ? [
        ...sandboxPaths.read.map((path) => t("toolApproval.readOnly", { path })),
        ...sandboxPaths.write.map((path) => t("toolApproval.writable", { path })),
      ]
    : [];

  // "Always" would cover every later push and merge, not just this kind.
  const offerAlways = !disclosure && toolName !== GITHUB_TOOL_NAME && (!computer || !!alwaysApp);
  const offerFullAccess = !disclosure && fullAccessAllowed && permissionMode !== "full" &&
    !!confirmation?.sessionId && !!confirmation?.runId;

  useShortcut("alwaysAllowToolRequest", () => allowByKey(true), {
    enabled: keyboardReady && offerAlways,
    claims: mayAllow,
    skipInTextFields: true,
    textFieldException: COMPOSER_INPUT_SELECTOR,
  });

  if (!showControls) return null;
  if (rememberedApproval === "pending" || ((autoAllowed || chatFullAccess) && !failed)) return null;

  const fullAccessMenu = offerFullAccess ? (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button
          size="xs"
          variant={offerAlways ? "outline" : "dark"}
          className="rounded-l-none px-1.5"
          aria-label="More ways to allow"
          disabled={pending !== null || failure === "gone"}
        >
          <HugeiconsIcon icon={ChevronDownStandardIcon} />
        </Button>
      </DropdownMenuTrigger>
      {/* The menu style forces --radius-lg, so the pill sets that. */}
      <DropdownMenuContent sideOffset={4} className="w-auto min-w-0 p-0.5 [--radius-lg:9999px]">
        <DropdownMenuItem
          variant="destructive"
          className="my-0 min-h-0 gap-1.5 rounded-md px-2.5 py-1 text-xs [&_svg:not([class*='size-'])]:size-3.5"
          disabled={pending !== null || failure === "gone"}
          onClick={() => setFullAccessOpen(true)}
        >
          <ShieldAlertGlyph />
          <span className="cap-centered">Full Access</span>
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  ) : null;

  return (
    <div ref={cardRef} data-slot="tool-confirmation-actions" className="flex flex-wrap items-center gap-2 pt-1">
      {disclosure ? (
        <p className="w-full text-xs text-muted-foreground">
          Send your attached image ({formatBytes(disclosure.size_bytes)}) to{" "}
          {disclosure.server} ({disclosure.tool}) at {disclosure.destination}?
          The server may keep it.
        </p>
      ) : null}
      {computer && !disclosure ? (
        <p className="w-full text-xs text-muted-foreground" data-slot="computer-use-ask">
          {computerReasons.length > 0
            ? t("computerUse.approval.because", { reasons: computerReasons.join("; ") })
            : t("computerUse.approval.note")}
        </p>
      ) : null}
      {sandboxPaths ? (
        <p className="w-full text-xs text-muted-foreground" data-slot="sandbox-paths">
          {sandboxGrants.length > 0
            ? t("toolApproval.sandboxed", { paths: sandboxGrants.join(", ") })
            : t("toolApproval.sandboxedNoPaths")}
        </p>
      ) : null}
      <div className="inline-flex gap-px">
        <Button
          size="xs"
          variant="dark"
          className={fullAccessMenu && !offerAlways ? "rounded-r-none" : undefined}
          aria-keyshortcuts={disclosure ? undefined : "Enter"}
          disabled={pending !== null || failure === "gone"}
          onClick={() => void resolve("allow")}
        >
          <span className="cap-centered">{t(disclosure ? "chatExtras.shareImageOnce" : "toolApproval.allow")}</span>
          {keyboardReady ? <AnswerKeys id="approveToolRequest" resting={!draftEmpty} /> : null}
        </Button>
        {offerAlways ? null : fullAccessMenu}
      </div>
      {offerAlways ? (
        <div className="inline-flex gap-px">
          <Button
            size="xs"
            variant="outline"
            className={fullAccessMenu ? "rounded-r-none" : undefined}
            disabled={pending !== null || failure === "gone"}
            onClick={() => void resolve("allow", !alwaysApp, false, alwaysApp ?? "")}
          >
            <span className="cap-centered">
              {alwaysApp ? t("computerUse.approval.alwaysAllowApp", { app: alwaysApp }) : t("toolApproval.always")}
            </span>
            {keyboardReady ? <AnswerKeys id="alwaysAllowToolRequest" resting={!draftEmpty} /> : null}
          </Button>
          {fullAccessMenu}
        </div>
      ) : null}
      <Button
        size="xs"
        variant="ghost"
        className="text-muted-foreground"
        aria-keyshortcuts={disclosure ? undefined : "Escape"}
        disabled={pending !== null || failure === "gone"}
        onClick={() => void resolve("deny")}
      >
        <span className="cap-centered">{t("toolApproval.deny")}</span>
        {keyboardReady ? <AnswerKeys id="declineToolRequest" /> : null}
      </Button>
      {offerFullAccess ? (
        <AlertDialog open={fullAccessOpen} onOpenChange={setFullAccessOpen}>
          <FullAccessConfirmContent
            onConfirm={() => {
              setFullAccessOpen(false);
              void resolve("allow", false, true);
            }}
            onClose={() => setFullAccessOpen(false)}
          />
        </AlertDialog>
      ) : null}
      {failure !== null ? (
        <span className="text-xs text-destructive">
          {failure === "gone"
            ? "This request is no longer waiting for an answer."
            : "Could not send your decision. Try again."}
        </span>
      ) : null}
    </div>
  );
}

export function withToolConfirmation(
  Component: ToolCallMessagePartComponent,
): ToolCallMessagePartComponent {
  const WithToolConfirmation: ToolCallMessagePartComponent = (props) => (
    <>
      <Component {...props} />
      <ToolConfirmationControls
        toolCallId={props.toolCallId}
        toolName={props.toolName}
        mcpTool={mcpToolFromProvenance((props as { provenance?: unknown }).provenance)}
        result={props.result}
        status={props.status}
      />
    </>
  );
  return WithToolConfirmation;
}
