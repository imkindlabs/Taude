// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import type { PendingAttachment } from "@assistant-ui/react";
import { canQueuePicture, queuedFiles, rememberPicture } from "../src/features/chat/utils/queued-pictures.ts";
import {
  canQueueAttachment,
  joinQueuedPrompts,
  prepareQueuedPromptFiles,
  queuedPromptMessage,
  snapshotQueuedTextPrompt,
} from "../src/features/chat/utils/queued-text-attachments.ts";
import { rememberTextAttachment } from "../src/features/chat/text-attachment-accept.ts";

const DATA = "data:image/png;base64,AAAA";

function pending(name: string, type: "image" | "document", more: object = {}): PendingAttachment {
  return {
    id: name,
    type,
    name,
    contentType: type === "image" ? "image/png" : "text/plain",
    file: new File(["x"], name),
    status: { type: "requires-action", reason: "composer-send" },
    ...more,
  } as PendingAttachment;
}

function picture(name: string): PendingAttachment {
  const added = pending(name, "image");
  rememberPicture(added.file, DATA);
  return added;
}

test("a picture joins the queue once the composer has read it, and is sent as it was added", async () => {
  assert.equal(canQueueAttachment(pending("unread.png", "image")), false);
  const shot = picture("shot.png");
  assert.equal(canQueueAttachment(shot), true);
  assert.equal(canQueuePicture({ ...shot, status: { type: "running", reason: "uploading", progress: 0 } }), false);
  assert.equal(canQueuePicture({ ...shot, mcpToolOnly: true } as PendingAttachment), false);

  const notes = pending("notes.txt", "document");
  rememberTextAttachment(notes.file, "hello");
  const queued = snapshotQueuedTextPrompt("look", [shot, notes]);
  assert.ok(queued);
  assert.deepEqual(queuedFiles(queued.attachments), {
    pictures: [{ name: "shot.png", src: DATA }],
    fileNames: ["notes.txt"],
  });
  const ready = await prepareQueuedPromptFiles(queued, async (_file, attachment) => attachment);
  assert.deepEqual(queuedPromptMessage(ready).attachments[0]?.content, [{ type: "image", image: DATA }]);
});

test("waiting messages join in order, each file staying with its own content", () => {
  const one = snapshotQueuedTextPrompt(" one ", [picture("1.png")]);
  const two = snapshotQueuedTextPrompt("", [picture("2.png"), picture("3.png")]);
  assert.ok(one && two);
  const joined = joinQueuedPrompts([one, { prompt: "middle" }, two]);
  assert.equal(joined?.prompt, "one\n\nmiddle");
  assert.deepEqual(joined?.attachments?.map(({ name }) => name), ["1.png", "2.png", "3.png"]);
  assert.deepEqual(joined?.attachmentFiles?.map(({ name }) => name), ["1.png", "2.png", "3.png"]);
  assert.deepEqual(joinQueuedPrompts([{ prompt: "a" }, { prompt: "b" }]), {
    prompt: "a\n\nb",
    attachments: undefined,
    attachmentFiles: undefined,
  });
  // One was prepared already: their files no longer pair up with their content.
  assert.equal(joinQueuedPrompts([one, { ...two, attachmentFiles: undefined }]), null);
});
