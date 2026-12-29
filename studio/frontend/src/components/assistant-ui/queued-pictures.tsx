// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { type CSSProperties, type FC, useState } from "react";
import { MediaViewer } from "@/components/media-viewer";
import type { QueuedPicture } from "@/features/chat/utils/queued-pictures";
import { useT } from "@/i18n";

const SHOWN = 4;

/** A waiting message's pictures as a small hand of cards. Click one to look at it. */
export const QueuedPictures: FC<{ pictures: readonly QueuedPicture[] }> = ({ pictures }) => {
  const t = useT();
  const [open, setOpen] = useState<number | null>(null);
  if (pictures.length === 0) return null;
  const cards = pictures.slice(0, SHOWN);
  const more = pictures.length - cards.length;
  const viewed = open === null ? undefined : pictures[Math.min(open, pictures.length - 1)];
  const step = (by: number) => setOpen((at) => ((at ?? 0) + by + pictures.length) % pictures.length);
  return (
    <>
      <span className="queued-pictures" style={{ "--cards": cards.length } as CSSProperties}>
        {cards.map((picture, index) => (
          <button
            // biome-ignore lint/suspicious/noArrayIndexKey: a waiting message's pictures keep their order
            key={index}
            type="button"
            className="queued-picture"
            style={{ "--card": index } as CSSProperties}
            aria-label={t("chatComposer.lookAtPicture", { name: picture.name })}
            title={picture.name}
            onClick={() => setOpen(index)}
          >
            <img src={picture.src} alt="" draggable={false} decoding="async" />
            {more > 0 && index === cards.length - 1 ? <span className="queued-picture-more">+{more}</span> : null}
          </button>
        ))}
      </span>
      {viewed ? (
        <MediaViewer
          open={true}
          onOpenChange={(next) => !next && setOpen(null)}
          title={viewed.name}
          media={true}
          noun="image"
          variant="lightbox"
          actions={{}}
          itemKey={String(open)}
          gallery={pictures.length > 1 ? { onPrevious: () => step(-1), onNext: () => step(1) } : undefined}
        >
          <img src={viewed.src} alt={viewed.name} className="max-h-full max-w-full object-contain" />
        </MediaViewer>
      ) : null}
    </>
  );
};
