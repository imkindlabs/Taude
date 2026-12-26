// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { ReactElement } from "react";
import { Button } from "@/components/ui/button";
import { ApiProviderLogo } from "@/features/chat/api-provider-logo";
import { OWN_SERVER_TYPES } from "@/features/chat/lib/own-server-types";
import { useExternalProvidersStore } from "@/features/chat/stores/external-providers-store";
import { useSettingsDialogStore } from "@/features/settings/stores/settings-dialog-store";
import { useT } from "@/i18n";
import { Tick02Icon } from "@/lib/tick-icon";
import { HugeiconsIcon } from "@hugeicons/react";

/** For someone whose model already runs in another program: nothing to download, only an address. */
export function OwnServer(): ReactElement {
  const t = useT();
  const connected = useExternalProvidersStore((s) =>
    s.providers.some((provider) => OWN_SERVER_TYPES.has(provider.providerType)),
  );
  return (
    <div className="bg-muted/40 mt-3 flex items-center gap-4 rounded-2xl px-5 py-4">
      <ApiProviderLogo providerType="llama_cpp" className="size-6 shrink-0" />
      <div className="min-w-0 flex-1">
        <div className="text-[0.9375rem] font-semibold">{t("onboarding.done.ownServer")}</div>
        <div className="text-muted-foreground mt-0.5 text-xs leading-relaxed">
          {t("onboarding.done.ownServerBody")}
        </div>
      </div>
      {connected ? (
        <span className="text-muted-foreground flex shrink-0 items-center gap-1.5 text-sm font-medium">
          <HugeiconsIcon icon={Tick02Icon} className="size-3.5" strokeWidth={2.5} />
          {t("onboarding.connect.connected")}
        </span>
      ) : (
        <Button
          variant="muted"
          className="h-9 shrink-0 rounded-full px-4 text-sm font-semibold"
          onClick={() => useSettingsDialogStore.getState().openDialog("connections")}
        >
          {t("onboarding.connect.connect")}
        </Button>
      )}
    </div>
  );
}
