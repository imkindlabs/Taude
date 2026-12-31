// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// Import-free so it is testable: app-sidebar.tsx pulls in the whole shell.

export type NavRowState = {
  disabled?: boolean;
  tooltip?: string;
  spinner?: boolean;
  pending?: boolean;
  pendingTooltip?: string;
};

/** A pending row stays enabled and spins rather than guessing a gray-out; both sites share it. */
export function resolveNavRowState(row: NavRowState): {
  disabled?: boolean;
  tooltip?: string;
  spinner?: boolean;
  pending: boolean;
} {
  if (row.pending) {
    return {
      disabled: false,
      tooltip: row.pendingTooltip,
      spinner: true,
      pending: true,
    };
  }
  return {
    disabled: row.disabled,
    tooltip: row.tooltip,
    spinner: row.spinner,
    pending: false,
  };
}

/** What is not pinned waits behind More, except `shown`: the page the person is on. */
export function placeNavRows<Id extends string>(
  rows: readonly { id: Id; pinned: boolean }[],
  shown: Id | null,
): { inline: Id[]; overflow: Id[] } {
  const inSidebar = (row: { id: Id; pinned: boolean }) => row.pinned || row.id === shown;
  return {
    inline: rows.filter(inSidebar).map((row) => row.id),
    overflow: rows.filter((row) => !inSidebar(row)).map((row) => row.id),
  };
}
