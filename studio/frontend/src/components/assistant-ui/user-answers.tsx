// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { askUserAnswers } from "@/features/chat";
import { MessagePrimitive, useAuiState } from "@assistant-ui/react";
import { type ReactElement, useMemo } from "react";

/** The user's own words. The answers to several questions stand under them, the questions in grey. */
export function UserWords(): ReactElement {
  const only = useAuiState(({ message }) => {
    const [part, more] = message.content;
    return part?.type === "text" && !more ? part.text : "";
  });
  const answers = useMemo(() => askUserAnswers(only), [only]);
  if (!answers) return <MessagePrimitive.Parts />;
  return (
    <dl data-slot="user-answers" className="flex flex-col gap-2">
      {answers.map(({ question, answer }, index) => (
        <div key={index}>
          <dt className="text-sm text-muted-foreground">{question}</dt>
          <dd>{answer}</dd>
        </div>
      ))}
    </dl>
  );
}
