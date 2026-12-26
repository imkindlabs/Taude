// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { type FC, Suspense, lazy } from "react";
import { passagePieces } from "@/features/chat/quotes/passage-pieces";

// Loaded only for a passage with a formula in it, when the reply it came from has loaded it already.
const Formula = lazy(() =>
  import("katex").then(({ default: katex }) => ({
    default: function Formula({ source }: { source: string }) {
      return (
        <span
          // biome-ignore lint/security/noDangerouslySetInnerHtml: KaTeX escapes its input, and trust is off
          dangerouslySetInnerHTML={{
            __html: katex.renderToString(source, { throwOnError: false, output: "html", trust: false }),
          }}
        />
      );
    },
  })),
);

/** A quoted passage as it was read: its formulas drawn, not spelled out. */
export const Passage: FC<{ text: string }> = ({ text }) =>
  passagePieces(text).map((piece, index) =>
    piece.formula ? (
      // biome-ignore lint/suspicious/noArrayIndexKey: a passage never changes
      <Suspense key={index} fallback={piece.text}>
        <Formula source={piece.text} />
      </Suspense>
    ) : (
      piece.text
    ),
  );
