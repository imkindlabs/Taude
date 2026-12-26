// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import type { Attachment, CompleteAttachment } from "@assistant-ui/react";

export type QueuedPicture = { name: string; src: string };

// The composer reads a picture as it is added; the queue takes it from here instead of reading it again.
const pictures = new WeakMap<File, string>();

export function rememberPicture(file: File, dataUrl: string): void {
  pictures.set(file, dataUrl);
}

function pictureOf(attachment: Attachment): string | undefined {
  // Pictures for MCP tools are checked against those tools as they are sent, so they are not kept.
  if (attachment.type !== "image" || (attachment as { mcpToolOnly?: boolean }).mcpToolOnly) return undefined;
  if (attachment.status.type !== "requires-action" || attachment.status.reason !== "composer-send") return undefined;
  return attachment.file && pictures.get(attachment.file);
}

export function canQueuePicture(attachment: Attachment): boolean {
  return pictureOf(attachment) !== undefined;
}

export function completePicture(attachment: Attachment): CompleteAttachment | null {
  const image = pictureOf(attachment);
  if (image === undefined) return null;
  return {
    id: attachment.id,
    type: "image",
    name: attachment.name,
    contentType: attachment.contentType,
    content: [{ type: "image", image }],
    status: { type: "complete" },
  };
}

/** What a waiting message shows of its files: pictures to look at, and the names of the rest. */
export function queuedFiles(attachments: readonly CompleteAttachment[] | undefined) {
  const shown: QueuedPicture[] = [];
  const names: string[] = [];
  for (const { name, content } of attachments ?? []) {
    const part = content.find((piece) => piece.type === "image");
    if (part?.type === "image") shown.push({ name, src: part.image });
    else names.push(name);
  }
  return { pictures: shown, fileNames: names };
}
