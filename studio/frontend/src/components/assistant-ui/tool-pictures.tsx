// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { openImageViewer } from "@/components/image-viewer";
// eslint-disable-next-line no-restricted-imports -- not exported by the feature barrel
import { withTypeExtension } from "@/features/browser/download-safety";
import { useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { urlToBlob } from "@/lib/native-files";
import { cn } from "@/lib/utils";

export interface ToolPicture {
  data: string;
  mimeType: string;
}

const srcOf = (picture: ToolPicture): string => `data:${picture.mimeType};base64,${picture.data}`;

/** A folded run shows this many side by side; the rest are behind the last one. */
const SIDE_BY_SIDE = 4;

/** The pictures a call returned: what the model saw. */
export function ToolPictures({
  pictures,
  together = false,
  className,
}: {
  pictures: readonly ToolPicture[];
  /** Under one folded line for several calls: smaller, and next to each other. */
  together?: boolean;
  className?: string;
}) {
  const t = useT();
  const open = (index: number) =>
    openImageViewer(
      pictures.map((picture, i) => ({
        key: String(i),
        title: `Tool result ${i + 1}`,
        fileName: withTypeExtension(`tool-result-${i + 1}`, picture.mimeType, true),
        load: () => urlToBlob(srcOf(picture)),
      })),
      index,
    );
  const row = together && pictures.length > 1;
  const shown = row ? pictures.slice(0, SIDE_BY_SIDE) : pictures;
  const more = pictures.length - shown.length;
  return (
    // items-start: a stretched flex child is enlarged to the full chat width.
    <div data-slot="tool-pictures" className={cn("flex items-start gap-2", row ? "flex-wrap" : "flex-col", className)}>
      {shown.map((picture, i) => (
        <button
          key={i}
          type="button"
          aria-label={t("library.viewer.openImageNamed", { prompt: `Tool result ${i + 1}` })}
          onClick={() => open(i)}
          className={cn(
            "max-w-full cursor-zoom-in rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
            // An SVG without a pixel width collapses to nothing in a shrink-wrapped button.
            !row && /^image\/svg/i.test(picture.mimeType) && "w-full",
          )}
        >
          <img
            src={srcOf(picture)}
            alt={`Tool result ${i + 1}`}
            loading="lazy"
            className={cn(
              "block rounded-lg border border-border",
              row
                ? "h-36 w-auto max-w-64 object-cover object-top"
                : together
                  ? "h-auto max-h-80 max-w-full"
                  : "h-auto max-h-[min(70dvh,620px)] max-w-full",
            )}
          />
        </button>
      ))}
      {more > 0 && (
        <button
          type="button"
          aria-label={t("chatExtras.activity.more", { count: more })}
          onClick={() => open(shown.length)}
          className="flex h-36 w-16 cursor-pointer items-center justify-center rounded-lg border border-border text-muted-foreground text-sm tabular-nums transition-colors hover:bg-accent hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          +{more}
        </button>
      )}
    </div>
  );
}
