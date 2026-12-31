// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { MoreHorizontalIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type CSSProperties, Fragment, type ReactElement, type ReactNode } from "react";
import {
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuSub,
  DropdownMenuSubTrigger,
} from "@/components/ui/dropdown-menu";
import {
  PLUS_MENU_MORE,
  type PlusMenuHeadingId,
  plusHeadingLabel,
  plusRowSegments,
} from "@/features/chat/stores/plus-menu-prefs-store";
import { useSettingsDialogStore } from "@/features/settings";
import { useT } from "@/i18n";
import { FilterHorizontalCircleIcon } from "@/lib/hugeicons-derived";
import {
  PlusItemText,
  PlusMenuGroup,
  type PlusMenuPlacement,
  PlusMenuSection,
  PlusSubContent,
  afterPlusPanelCloses,
} from "./plus-menu-parts";

const SMALL = 272;

/** Small beside the plus; Settings can widen it up to the whole message box. */
export function plusPanelStyle(placement: PlusMenuPlacement | null, percent: number): CSSProperties | undefined {
  if (!placement) return undefined;
  return {
    width: `max(min(${placement.width}px, calc(${SMALL}px * var(--ui-space-scale, 1))), ${Math.round((placement.width * percent) / 100)}px)`,
  };
}

/** The + menu's rows. The last group waits behind "More"; a search lays everything out flat. */
export function PlusMenuRows({
  groups,
  query,
  headings,
  row,
  section,
}: {
  groups: readonly { heading: PlusMenuHeadingId | null; rows: readonly string[] }[];
  query: string;
  /** Sections the user named themselves; the others are told apart by a line. */
  headings: Record<string, string>;
  row: (key: string) => ReactNode;
  section: (key: string) => ReactNode;
}): ReactElement {
  const t = useT();
  const rows = (keys: readonly string[]) => keys.map((key) => <Fragment key={key}>{row(key)}</Fragment>);
  if (query) {
    return (
      <>
        {groups.flatMap((group) =>
          plusRowSegments(group.rows).map((segment) => (
            <PlusMenuGroup key={segment.keys[0]}>
              {segment.section ? section(segment.keys[0]) : rows(segment.keys)}
            </PlusMenuGroup>
          )),
        )}
      </>
    );
  }
  // The long lists of apps and skills have rows of their own that open them; here they only turn up in a search.
  const listed = groups
    .map((group) => ({
      heading: group.heading,
      rows: plusRowSegments(group.rows).flatMap((segment) => (segment.section ? [] : segment.keys)),
    }))
    .filter((group) => group.rows.length > 0);
  const more = listed.find((group) => group.heading === PLUS_MENU_MORE);
  const shown = listed.filter((group) => group !== more);
  return (
    <>
      {shown.map((group, index) => (
        <Fragment key={group.heading ?? `top-${index}`}>
          {index > 0 ? <DropdownMenuSeparator className="plus-menu-line" /> : null}
          <PlusMenuGroup>
            {group.heading && headings[group.heading] ? (
              <PlusMenuSection>{plusHeadingLabel(group.heading, headings, t)}</PlusMenuSection>
            ) : null}
            {rows(group.rows)}
          </PlusMenuGroup>
        </Fragment>
      ))}
      {shown.length > 0 ? <DropdownMenuSeparator className="plus-menu-line" /> : null}
      <PlusMenuGroup>
        <DropdownMenuSub>
          <DropdownMenuSubTrigger>
            <HugeiconsIcon icon={MoreHorizontalIcon} strokeWidth={2} />
            <PlusItemText label={plusHeadingLabel(PLUS_MENU_MORE, headings, t)} />
          </DropdownMenuSubTrigger>
          <PlusSubContent likeMenu={true} className="w-[calc(248px*var(--ui-space-scale,1))]">
            {more ? (
              <>
                {rows(more.rows)}
                <DropdownMenuSeparator className="plus-menu-line" />
              </>
            ) : null}
            <DropdownMenuItem
              onSelect={() =>
                afterPlusPanelCloses(() =>
                  useSettingsDialogStore.getState().openDialog("chat", { scrollTarget: "chat-menu" }),
                )
              }
            >
              <HugeiconsIcon icon={FilterHorizontalCircleIcon} strokeWidth={1.75} />
              <PlusItemText label={t("chatComposer.customizeMenu")} />
            </DropdownMenuItem>
          </PlusSubContent>
        </DropdownMenuSub>
      </PlusMenuGroup>
    </>
  );
}
