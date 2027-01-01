// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import {
  Edit03Icon,
  MagicWand01Icon,
  ZoomInAreaIcon,
} from "@hugeicons/core-free-icons";
import type { IconSvgElement } from "@hugeicons/react";
import type { TranslationKey } from "@/i18n/messages";
// Relative with .ts: the node tests import this file and cannot resolve @/.
import { ExpandArrowsIcon } from "../../lib/expand-icons.ts";
import { AiImageIcon } from "../../lib/hugeicons-derived.ts";
import { ImagesIcon } from "../../lib/hugeicons-derived.ts";
import { PaintbrushIcon } from "../../lib/paintbrush-icon.ts";

export type WorkflowId =
  | "create"
  | "transform"
  | "inpaint"
  | "extend"
  | "upscale"
  | "reference"
  | "edit";

/** `requires` is the backend workflow id the loaded model must support; null = always. */
export const WORKFLOW_TABS: Array<{
  id: WorkflowId;
  /** English, for the messages that are. What the reader sees comes from `nameKey`. */
  label: string;
  nameKey: TranslationKey;
  heading?: string;
  requires: string | null;
  icon: IconSvgElement;
  hint: string;
}> = [
  {
    id: "create",
    label: "Create",
    nameKey: "library.imagePage.create",
    heading: "Create images",
    requires: null,
    // Not the pencil: that is the sidebar's New chat icon.
    icon: AiImageIcon,
    hint: "Generate images from prompts",
  },
  {
    id: "edit",
    label: "Edit",
    nameKey: "library.chats.menu.edit",
    icon: Edit03Icon,
    requires: "edit",
    hint: "Change an image with an instruction",
  },
  {
    id: "transform",
    label: "Transform",
    nameKey: "library.imagePage.transform",
    icon: MagicWand01Icon,
    requires: "img2img",
    hint: "Redraw an image from your prompt",
  },
  {
    id: "inpaint",
    label: "Inpaint",
    nameKey: "library.imagePage.inpaint",
    icon: PaintbrushIcon,
    requires: "inpaint",
    hint: "Regenerate a painted region",
  },
  {
    id: "extend",
    label: "Extend",
    nameKey: "library.imagePage.extend",
    icon: ExpandArrowsIcon,
    requires: "outpaint",
    hint: "Grow the canvas and fill the edges",
  },
  {
    id: "upscale",
    label: "Upscale",
    nameKey: "library.imagePage.upscale",
    icon: ZoomInAreaIcon,
    requires: "upscale",
    hint: "Enlarge and re-detail an image",
  },
  {
    id: "reference",
    label: "Reference",
    nameKey: "library.imagePage.reference",
    icon: ImagesIcon,
    requires: "reference",
    hint: "Generate guided by a reference image",
  },
];

/** Create and Edit only: the others need a strength or mask, which servers' /images/edits do not take uniformly. */
export const CONNECTION_WORKFLOWS: readonly WorkflowId[] = ["create", "edit"];

export const BACKEND_WORKFLOW_RECIPE_LABELS: Record<string, string> = {
  txt2img: "Create",
  img2img: "Transform",
  edit: "Edit",
  inpaint: "Inpaint",
  outpaint: "Extend",
  upscale: "Upscale",
  reference: "Reference",
  controlnet: "ControlNet",
};

export function recipeWorkflowLabel(workflow: string | null | undefined): string {
  if (!workflow || workflow === "txt2img") return "Create";
  return BACKEND_WORKFLOW_RECIPE_LABELS[workflow] ?? workflow;
}

export function recipeWorkflowTab(workflow: string | null | undefined): WorkflowId {
  return WORKFLOW_TABS.find((t) => t.requires === workflow)?.id ?? "create";
}
