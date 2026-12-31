// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useNavigate } from "@tanstack/react-router";
import { Cloud, ComputerIcon, Search01Icon, ServerStack01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { Dialog as DialogPrimitive } from "radix-ui";
import { type ReactElement, type ReactNode, useCallback, useEffect, useState } from "react";
import type { BatAct } from "@/assets/bat";
import { armPlusMenuHint } from "@/components/assistant-ui/plus-menu-hint";
import { Bat } from "@/components/bat";
import { ModalDragStrip } from "@/components/tauri/modal-drag-strip";
import { Button } from "@/components/ui/button";
import { Dialog, DialogPortal } from "@/components/ui/dialog";
import { ShortcutKbd } from "@/components/ui/shortcut-kbd";
import { newConnectionRequest } from "@/features/chat/external-providers";
import { useExternalProvidersStore } from "@/features/chat/stores/external-providers-store";
import { formatBytes } from "@/features/hub/lib/format";
import { OwnerAvatar } from "@/features/hub/catalog/owner-avatar";
import { useUserProfileStore } from "@/features/profile/stores/user-profile-store";
import { triggerShortcut } from "@/features/settings/hooks/use-shortcut";
import { useSettingsDialogStore } from "@/features/settings/stores/settings-dialog-store";
import { useTheme } from "@/features/settings/stores/theme-store";
import { useT } from "@/i18n";
import { useDocumentFlag } from "@/lib/document-flag";
import { createNavigationNonce } from "@/lib/navigation-nonce";
import { MODAL_SURFACE, useSurfaceRef } from "@/lib/surface-registry";
import { cn } from "@/lib/utils";
import { saveOnboarding } from "../api";
import { ONBOARDING_PAGES, type OnboardingPageId, greetingName, shortCardName } from "../lib/pages";
import { useOnboardingStore } from "../store";
import { type DeviceSummary, useDeviceSummary } from "../use-device-summary";
import { type FirstModel, useFirstModels } from "../use-first-models";
import { Answers } from "./answers";
import { LookStep } from "./look-step";
import { NameStep } from "./name-step";

const LEAVE_MS = 200;

/** What the welcome ends in. */
type Ending = { kind: "chat" } | { kind: "models" } | { kind: "connections"; type?: string } | { kind: "start"; model: FirstModel };

function whenReady(attempt: () => boolean): void {
  const deadline = Date.now() + 3000;
  const tick = () => {
    if (!attempt() && Date.now() < deadline) window.setTimeout(tick, 120);
  };
  window.setTimeout(tick, 120);
}

function computerLine(device: DeviceSummary, t: ReturnType<typeof useT>): string {
  if (device.status !== "ready") return t("onboarding.where.hereText");
  const name = device.gpuName ? shortCardName(device.gpuName) : device.appleSilicon ? "Apple Silicon" : null;
  if (!name) return t("onboarding.where.hereNoCard");
  const gb = device.unifiedMemory ? device.ramGb : device.vramGb;
  return `${gb ? `${name}, ${Math.round(gb)} GB` : name} · ${t("onboarding.where.hereText")}`;
}

function Question({ title, text }: { title: string; text: string }): ReactElement {
  return (
    <>
      <DialogPrimitive.Title className="text-balance font-heading font-semibold text-ui-30 leading-[1.15] tracking-[-0.02em]">
        {title}
      </DialogPrimitive.Title>
      <DialogPrimitive.Description className="mt-2 text-balance text-muted-foreground text-ui-15 leading-snug">
        {text}
      </DialogPrimitive.Description>
    </>
  );
}

/** The bat stands on the answers. Everything under them moves with their height, he and the question do not. */
function Step({
  act,
  evil,
  title,
  text,
  children,
  footer,
}: {
  act: BatAct;
  evil: boolean;
  title: string;
  text: string;
  children: ReactNode;
  footer: ReactNode;
}): ReactElement {
  return (
    <>
      <div className="flex items-end justify-between gap-4 max-sm:gap-2">
        <div key={title} className="min-w-0 flex-1 animate-in fade-in slide-in-from-bottom-2 pb-6 duration-300">
          <Question title={title} text={text} />
        </div>
        <Bat
          act={act}
          evil={evil}
          loop={act === "think"}
          className="z-10 me-[calc(44px*var(--ui-space-scale,1))] mt-14 size-[calc(102px*var(--ui-space-scale,1))] max-sm:me-2 max-sm:size-[calc(68px*var(--ui-space-scale,1))] [@media(max-height:36rem)]:mt-6 [@media(max-height:32rem)]:size-[calc(68px*var(--ui-space-scale,1))]"
        />
      </div>
      <div
        key={`${title} answers`}
        className="min-h-[calc(22rem*var(--ui-space-scale,1))] animate-in fade-in slide-in-from-bottom-3 duration-300 [@media(max-height:40rem)]:min-h-0"
      >
        {children}
        <div className="mt-6 flex items-center gap-2 [&>[data-variant=ghost]:first-child]:-ms-4">{footer}</div>
      </div>
    </>
  );
}

function Places({ total, at }: { total: number; at: number }): ReactElement {
  const t = useT();
  return (
    <span className="ms-auto flex items-center gap-1.5">
      <span className="sr-only">{t("onboarding.progress", { current: at + 1, total })}</span>
      {Array.from({ length: total }, (_, index) => (
        <span
          // biome-ignore lint/suspicious/noArrayIndexKey: the squares never change places
          key={index}
          aria-hidden="true"
          className={cn("size-2 rounded-[2px]", index <= at ? "bg-switched-on" : "bg-muted-foreground/25")}
        />
      ))}
    </span>
  );
}

function ModelStep({
  onStart,
  onAll,
  ...step
}: {
  onStart: (model: FirstModel) => void;
  onAll: () => void;
  evil: boolean;
  card: string | null;
  footer: ReactNode;
}): ReactElement {
  const t = useT();
  const models = useFirstModels();
  const { evil, card, footer } = step;
  const all = {
    id: "all",
    icon: <HugeiconsIcon icon={Search01Icon} strokeWidth={1.75} className="size-5" />,
    title: t("onboarding.model.all"),
    text: t("onboarding.model.allText"),
    onPick: onAll,
  };
  const last = (models?.length ?? 0) - 1;
  return (
    <Step
      act={models === undefined ? "think" : models.length > 0 ? "done" : "oops"}
      evil={evil}
      title={t("onboarding.model.title")}
      text={
        models?.length === 0
          ? t("onboarding.model.none")
          : card
            ? t("onboarding.model.text", { card })
            : t("onboarding.model.textNoCard")
      }
      footer={footer}
    >
      {models === undefined ? (
        <div aria-hidden="true" className="flex flex-col gap-2">
          {[0, 1, 2].map((row) => (
            <div
              key={row}
              className="h-[calc(66px*var(--ui-space-scale,1))] animate-pulse rounded-lg border border-border bg-muted/40"
            />
          ))}
        </div>
      ) : (
        <Answers
          label={t("onboarding.model.title")}
          answers={[
            ...models.map((model, index) => {
              const [owner, repo] = model.id.split("/");
              return {
                id: model.id,
                icon: <OwnerAvatar owner={owner ?? ""} repoName={repo} size="sm" remote={false} />,
                title: model.name,
                note: model.meta.isDownloaded ? t("onboarding.model.here") : formatBytes(model.bytes),
                text: t(
                  index === 0 ? "onboarding.model.best" : index === last ? "onboarding.model.quick" : "onboarding.model.middle",
                ),
                onPick: () => onStart(model),
              };
            }),
            all,
          ]}
        />
      )}
    </Step>
  );
}

export function Welcome({ pages }: { pages: OnboardingPageId[] }): ReactElement {
  const t = useT();
  const navigate = useNavigate();
  const close = useOnboardingStore((s) => s.close);
  const name = greetingName(useUserProfileStore((s) => s.displayName));
  const { resolved } = useTheme();
  const device = useDeviceSummary();
  const [open, setOpen] = useState(true);
  const [index, setIndex] = useState(0);
  const [choosing, setChoosing] = useState(false);
  const surfaceRef = useSurfaceRef(MODAL_SURFACE);
  const page = pages[index] ?? "done";
  useDocumentFlag("data-welcome-open", open);

  useEffect(() => {
    if (open) return;
    const timer = window.setTimeout(close, LEAVE_MS);
    return () => window.clearTimeout(timer);
  }, [open, close]);

  const go = (to: number, model = false) => {
    // Closed half way, it opens again at the first question without an answer.
    if (to > index) void saveOnboarding(pages.slice(0, to)).catch(() => {});
    setIndex(Math.max(to, 0));
    setChoosing(model);
  };

  const end = useCallback(
    (ending: Ending) => {
      void saveOnboarding([...ONBOARDING_PAGES], true).catch(() => {});
      setOpen(false);
      armPlusMenuHint();
      if (ending.kind === "start") {
        const newChat = createNavigationNonce();
        useExternalProvidersStore
          .getState()
          .setChatModelRequest({ checkpoint: ending.model.id, newChat, meta: ending.model.meta });
        void navigate({ to: "/chat", search: { new: newChat } });
        return;
      }
      if (ending.kind === "chat") return;
      void navigate({ to: "/chat" });
      if (ending.kind === "models") whenReady(() => triggerShortcut("openModelPicker"));
      else useSettingsDialogStore.getState().openConnectionSettings(newConnectionRequest(ending.type));
    },
    [navigate],
  );

  const back = choosing ? () => go(index) : index > 0 ? () => go(index - 1) : null;
  const evil = page !== "welcome" && resolved === "dark";
  const card = device.status === "ready" && device.gpuName ? shortCardName(device.gpuName) : null;

  const buttons = (next: (() => void) | null) => (
    <>
      {next ? (
        <Button type="button" variant="dark" size="lg" className="min-w-28 rounded-lg px-5" onClick={next}>
          {t("onboarding.continue")}
          <ShortcutKbd className="bg-current/15 text-xs">↵</ShortcutKbd>
        </Button>
      ) : null}
      {back ? (
        <Button type="button" variant="ghost" size="lg" className="rounded-lg text-muted-foreground" onClick={back}>
          {t("onboarding.back")}
        </Button>
      ) : null}
      {next || choosing ? null : (
        <Button
          type="button"
          variant="ghost"
          size="lg"
          className="rounded-lg text-muted-foreground"
          onClick={() => end({ kind: "chat" })}
        >
          {t("onboarding.where.later")}
        </Button>
      )}
      <Places total={pages.length} at={index} />
    </>
  );
  const next = () => go(index + 1);

  return (
    <Dialog open={open} onOpenChange={(wanted) => !wanted && (back ?? (() => end({ kind: "chat" })))()}>
      <DialogPortal>
        <DialogPrimitive.Content
          ref={surfaceRef}
          data-onboarding=""
          onOpenAutoFocus={(event) => event.preventDefault()}
          onCloseAutoFocus={(event) => event.preventDefault()}
          onInteractOutside={(event) => event.preventDefault()}
          className="fixed inset-x-0 top-[var(--studio-window-chrome-top,0px)] bottom-0 z-50 flex flex-col bg-background text-foreground outline-none duration-200 data-closed:animate-out data-closed:fade-out-0 data-open:animate-in data-open:fade-in-0"
        >
          <ModalDragStrip />
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="absolute end-4 top-3 z-10 rounded-md text-muted-foreground"
            onClick={() => end({ kind: "chat" })}
          >
            {t("onboarding.skip")}
          </Button>
          <div className="flex min-h-0 flex-1 overflow-y-auto px-6 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
            <div className="m-auto w-full max-w-[calc(40rem*var(--ui-space-scale,1))] py-5">
              {page === "welcome" ? (
                <Step
                  act="nap"
                  evil={false}
                  title={t("onboarding.name.title")}
                  text={t("onboarding.name.text")}
                  footer={buttons(next)}
                >
                  <NameStep onNext={next} />
                </Step>
              ) : page === "look" ? (
                <Step
                  act="idle"
                  evil={evil}
                  title={name ? t("onboarding.look.titleName", { name }) : t("onboarding.look.title")}
                  text={t("onboarding.look.text")}
                  footer={buttons(next)}
                >
                  <LookStep onNext={next} />
                </Step>
              ) : choosing ? (
                <ModelStep
                  evil={evil}
                  card={card}
                  footer={buttons(null)}
                  onStart={(model) => end({ kind: "start", model })}
                  onAll={() => end({ kind: "models" })}
                />
              ) : (
                <Step
                  act="work"
                  evil={evil}
                  title={t("onboarding.where.title")}
                  text={t("onboarding.where.text")}
                  footer={buttons(null)}
                >
                  <Answers
                    label={t("onboarding.where.title")}
                    answers={[
                      {
                        id: "here",
                        icon: <HugeiconsIcon icon={ComputerIcon} strokeWidth={1.75} className="size-5" />,
                        title: t("onboarding.where.here"),
                        text: computerLine(device, t),
                        onPick: () => go(index, true),
                      },
                      {
                        id: "server",
                        icon: <HugeiconsIcon icon={ServerStack01Icon} strokeWidth={1.75} className="size-5" />,
                        title: t("onboarding.where.server"),
                        text: t("onboarding.where.serverText"),
                        onPick: () => end({ kind: "connections", type: "llama_cpp" }),
                      },
                      {
                        id: "account",
                        icon: <HugeiconsIcon icon={Cloud} strokeWidth={1.75} className="size-5" />,
                        title: t("onboarding.where.account"),
                        text: t("onboarding.where.accountText"),
                        onPick: () => end({ kind: "connections" }),
                      },
                    ]}
                  />
                </Step>
              )}
            </div>
          </div>
        </DialogPrimitive.Content>
      </DialogPortal>
    </Dialog>
  );
}
