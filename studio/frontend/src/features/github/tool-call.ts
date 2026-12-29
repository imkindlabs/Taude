// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

export const GITHUB_TOOL_NAME = "github";

/** Before an account is connected the tool takes no action: calling it only shows the button. */
export const asksToConnect = (args: Record<string, unknown>): boolean => args.action === undefined;
