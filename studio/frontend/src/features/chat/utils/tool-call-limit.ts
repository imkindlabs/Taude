// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

export interface ToolCallLimits {
  maxToolCallsPerMessage: number;
  maxToolCallsInCode: number;
}

/** How many tools one message may use. A talk is brought to an answer after a while; a coding job goes on
 *  until it is done, unless a limit was set for it. The phone follows the same rule
 *  (backend/core/linked_devices/turns.py). */
export function toolCallLimit(limits: ToolCallLimits, inCode: boolean): number {
  return inCode ? limits.maxToolCallsInCode : limits.maxToolCallsPerMessage;
}
