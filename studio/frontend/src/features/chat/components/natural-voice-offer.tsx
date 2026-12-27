// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { VoicePlay } from "@/components/voice-picker";
import { Button } from "@/components/ui/button";
import { useT } from "@/i18n";
import type { ReactElement } from "react";
import { useVoicePreview, voiceClip } from "../voice/voice-preview";

/** Inside the note that offers the natural voice: hear it first, then get it. */
export function NaturalVoiceOffer({ voice, name, size, onDownload }: {
  voice: string;
  name: string;
  size: string;
  onDownload: () => void;
}): ReactElement {
  const t = useT();
  const preview = useVoicePreview();
  return (
    <div className="mt-2.5 flex items-center gap-2">
      <VoicePlay
        id={voice}
        name={name}
        start={(told) => {
          // The plain voice is still reading when this is offered.
          window.speechSynthesis?.cancel();
          return voiceClip(voice)(told);
        }}
        preview={preview}
        className="h-8 w-auto gap-2 bg-foreground/8 px-3 text-ui-13 hover:bg-foreground/12"
      >
        <span className="text-foreground">{t("settings.voice.readAloud.listen")}</span>
      </VoicePlay>
      <Button size="sm" onClick={onDownload}>
        {t("settings.voice.readAloud.naturalDownload")}
        <span className="opacity-60">{size}</span>
      </Button>
    </div>
  );
}
