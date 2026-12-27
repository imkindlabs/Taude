// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { BleepMascot } from "@/components/bleep-mascot";
import { isLoopbackUrl, isPrivateLanUrl } from "@/features/browser/address";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import type { ReactElement } from "react";
import { parseExternalModelId } from "../external-providers";
import { useChatRuntimeStore } from "../stores/chat-runtime-store";
import { useExternalProvidersStore } from "../stores/external-providers-store";

/** The company that still reads along, whatever Bleep itself forgets. Null with a model of one's own. */
function useOutsideReader(): string | null {
  const checkpoint = useChatRuntimeStore((s) => s.params.checkpoint);
  const providerId = parseExternalModelId(checkpoint)?.providerId;
  const provider = useExternalProvidersStore((s) => s.providers.find((one) => one.id === providerId));
  if (!provider || isLoopbackUrl(provider.baseUrl) || isPrivateLanUrl(provider.baseUrl)) return null;
  return provider.name;
}

/** The start of a temporary chat: it is off the record, and his lips are sealed. */
export function TemporaryChatWelcome(): ReactElement {
  const t = useT();
  const reader = useOutsideReader();
  return (
    <div className="flex flex-col items-center text-center">
      <BleepMascot state="hush" className="size-[calc(85px*var(--ui-space-scale,1))]" />
      <h1 className="unsloth-welcome-title relative mt-3 text-3xl tracking-[-0.02em]">
        {t("welcome.temporaryChat")}
        <span aria-hidden={true} className="censor-lift" />
      </h1>
      <p className="fade-in mt-2 animate-in text-balance text-sm text-muted-foreground duration-300">
        {t("welcome.temporaryChatDescription")}
        {reader ? (
          <>
            <br />
            {t("temporaryChat.stillReads", { provider: reader })}
          </>
        ) : null}
      </p>
    </div>
  );
}
