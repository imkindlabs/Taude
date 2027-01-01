// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { useEffect, useRef } from "react";
import { neighbourId } from "./lib/image-wall";

const TYPES_HERE = "input, textarea, select, [contenteditable]:not([contenteditable=false]), [role=slider]";

/** Arrow keys go to the next image, Escape back to all. Menus and dialogs keep their own keys. */
export function useImageKeys({
  on,
  images,
  id,
  onShow,
  onClose,
}: {
  on: boolean;
  images: readonly { id: string }[];
  id: string | null;
  onShow: (id: string) => void;
  onClose: () => void;
}) {
  const latest = useRef({ images, id, onShow, onClose });
  useEffect(() => {
    latest.current = { images, id, onShow, onClose };
  });
  useEffect(() => {
    if (!on) return;
    const press = (event: KeyboardEvent) => {
      if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
      if (event.target instanceof Element && event.target.closest(TYPES_HERE)) return;
      if (document.querySelector('[role="dialog"], [role="menu"]')) return;
      const now = latest.current;
      if (event.key === "Escape") {
        event.preventDefault();
        now.onClose();
        return;
      }
      if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
      const forward = (event.key === "ArrowRight") !== (document.documentElement.dir === "rtl");
      const next = now.id ? neighbourId(now.images, now.id, forward ? 1 : -1) : null;
      if (!next) return;
      event.preventDefault();
      now.onShow(next);
    };
    window.addEventListener("keydown", press);
    return () => window.removeEventListener("keydown", press);
  }, [on]);
}
