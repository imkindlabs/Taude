// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { useAui, useAuiState } from "@assistant-ui/react";
import { type FC, useEffect, useState } from "react";
import { forgetRewound, undoRewind, useRewound } from "@/features/chat/utils/rewind-chat";
import { useT } from "@/i18n";
import { toast } from "@/lib/toast";

/** Where the chat was taken back to, with the way forward again. It stands under the last message, or over
 *  the message box when none is left, until the next message is sent. */
export const RewoundLine: FC<{ over?: "box" }> = ({ over }) => {
  const t = useT();
  const aui = useAui();
  const [busy, setBusy] = useState(false);
  const thread = useAuiState(({ threadListItem }) => threadListItem.id);
  const last = useAuiState(({ thread: { messages } }) => messages.at(-1)?.id ?? null);
  const rewound = useRewound((state) => state.byThread[thread]);
  const here = rewound?.at === last;
  // The chat went on. A message from before the rewind only means that the list has yet to follow.
  const passed = Boolean(rewound && !here && last && !rewound.before.messages.some(({ message }) => message.id === last));
  useEffect(() => {
    if (passed) forgetRewound(thread);
  }, [passed, thread]);
  if (!here || (last === null) !== (over === "box")) return null;
  const undo = async () => {
    setBusy(true);
    try {
      await undoRewind(aui);
    } catch {
      toast.error(t("rewind.undoFailed"));
    } finally {
      setBusy(false);
    }
  };
  return (
    <div
      role="status"
      className={
        over === "box"
          ? "flex flex-wrap items-center gap-x-2 px-3 pb-2 text-muted-foreground text-ui-13p5"
          : "mx-auto flex w-full max-w-(--thread-content-max-width) flex-wrap items-center gap-x-2 pt-1 pb-4 text-muted-foreground text-ui-13p5"
      }
    >
      <span>{t("rewind.here")}</span>
      {rewound.files > 0 && (
        <span>
          · {rewound.files === 1 ? t("rewind.restoredOne") : t("rewind.restoredMany", { count: rewound.files })}
        </span>
      )}
      <button
        type="button"
        disabled={busy}
        onClick={() => void undo()}
        className="cursor-pointer rounded-sm underline decoration-from-font underline-offset-4 outline-none transition-colors hover:text-foreground focus-visible:ring-1 focus-visible:ring-ring disabled:opacity-50"
      >
        {t("rewind.undoRewind")}
      </button>
    </div>
  );
};
