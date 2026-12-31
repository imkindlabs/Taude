// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// Tool calls that stay visible whatever the fold preferences say; shared by the group and header.

import { asksToConnect, GITHUB_TOOL_NAME } from "../../features/github/tool-call.ts";
import { MEDIA_CHAT_TOOLS, hasCreatedFiles } from "./sandbox-files.ts";

export interface ToolPartLike {
  readonly type: string;
  readonly toolName?: string;
  readonly toolCallId?: string;
  readonly args?: unknown;
  readonly result?: unknown;
}

export function carriesImages(result: unknown): boolean {
  if (typeof result !== "object" || result === null) {
    return false;
  }
  const v = result as { text?: unknown; images?: unknown };
  return (
    typeof v.text === "string" &&
    Array.isArray(v.images) &&
    v.images.length > 0 &&
    v.images.every(
      (img: unknown) =>
        typeof img === "object" &&
        img !== null &&
        typeof (img as { data?: unknown }).data === "string" &&
        typeof (img as { mimeType?: unknown }).mimeType === "string",
    )
  );
}

/** Holds nothing but pictures, and those can stand under the line of a folded run. */
export const onlyPictures = (part: ToolPartLike): boolean =>
  carriesImages(part.result) && !holdsOwnOutput({ ...part, result: "" });

/** The code tools name the pictures they drew instead of carrying them. */
function drewPictures(result: unknown): boolean {
  const images = (result as { images?: unknown } | null | undefined)?.images;
  return Array.isArray(images) && images.length > 0;
}

/** The call that shows the Connect GitHub button. */
const offersToConnectGitHub = (part: ToolPartLike): boolean =>
  part.toolName === GITHUB_TOOL_NAME &&
  part.result !== undefined &&
  asksToConnect((part.args ?? {}) as Record<string, unknown>);

/** Canvases, charts drawn in Python, generated images and videos, results that carry images and anything
 *  that wrote a file: their output lives only in the card, so it is never tucked away. In the user's
 *  own folder a file is where it belongs already, and its card says nothing of it. */
export function holdsOwnOutput(part: ToolPartLike, ownFolder = false): boolean {
  return (
    part.type === "tool-call" &&
    (part.toolName === "render_html" ||
      part.toolName === "ask_user" ||
      part.toolName === "connect_app" ||
      offersToConnectGitHub(part) ||
      (part.toolName === "python" && drewPictures(part.result)) ||
      part.toolName === "image_generation" ||
      MEDIA_CHAT_TOOLS.has(part.toolName ?? "") ||
      carriesImages(part.result) ||
      (!ownFolder && hasCreatedFiles(part.toolName, part.result)))
  );
}

/** A blocking allow or deny prompt must never sit behind a collapsed header. */
export function awaitsConfirmation(
  part: ToolPartLike,
  toolConfirmations: Record<string, unknown>,
): boolean {
  return (
    part.type === "tool-call" &&
    part.toolCallId !== undefined &&
    Object.prototype.hasOwnProperty.call(toolConfirmations, part.toolCallId)
  );
}

/** The run stands still until the person answers: allow or deny, a question, an app to connect. */
export function waitsForPerson(part: ToolPartLike, toolConfirmations: Record<string, unknown>): boolean {
  return (
    awaitsConfirmation(part, toolConfirmations) ||
    (part.type === "tool-call" &&
      part.result === undefined &&
      (part.toolName === "ask_user" || part.toolName === "connect_app"))
  );
}

export function toolRunIsExempt(
  parts: readonly ToolPartLike[],
  start: number,
  end: number,
  toolConfirmations: Record<string, unknown>,
  ownFolder = false,
): boolean {
  for (let i = start; i <= end && i < parts.length; i += 1) {
    const part = parts[i];
    if (!part) {
      continue;
    }
    if (holdsOwnOutput(part, ownFolder) || awaitsConfirmation(part, toolConfirmations)) {
      return true;
    }
  }
  return false;
}
