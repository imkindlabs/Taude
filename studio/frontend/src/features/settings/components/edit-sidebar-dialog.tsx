// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { DragDropVerticalIcon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { Reorder, useDragControls } from "motion/react";
import type { ReactElement } from "react";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useT } from "@/i18n";
import type { SidebarNavItemPref } from "../stores/appearance-custom-store";
import { useEditSidebarDialog } from "../stores/edit-sidebar-store";
import { NAV_ITEM_META, SidebarSide, useSidebarNavChoices } from "./sidebar-nav-customizer";

function Row({
  id,
  shown,
  onShown,
}: {
  id: SidebarNavItemPref["id"];
  shown: boolean;
  onShown: (next: boolean) => void;
}): ReactElement {
  const t = useT();
  const drag = useDragControls();
  const { icon, labelKey } = NAV_ITEM_META[id];
  return (
    <Reorder.Item
      value={id}
      dragListener={false}
      dragControls={drag}
      layout="position"
      whileDrag={{ scale: 1.02, backgroundColor: "var(--popover)", boxShadow: "0 8px 24px rgb(0 0 0 / 0.3)", zIndex: 10 }}
      className="relative flex h-10 items-center rounded-[9px] pe-2 hover:bg-wash-8"
    >
      <label className="flex h-full min-w-0 flex-1 cursor-pointer items-center gap-3.5 ps-2.5 text-ui-14">
        <Checkbox checked={shown} onCheckedChange={(next) => onShown(next === true)} className="size-[calc(18px*var(--ui-space-scale,1))] cursor-pointer" />
        <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-[calc(18px*var(--ui-space-scale,1))] shrink-0" />
        <span className="truncate">{t(labelKey)}</span>
      </label>
      <button
        type="button"
        aria-label={t("settings.appearance.sidebarNav.dragToReorder")}
        onPointerDown={(event) => {
          event.preventDefault();
          drag.start(event);
        }}
        className="flex size-7 shrink-0 cursor-grab touch-none items-center justify-center rounded-md text-muted-foreground/60 hover:text-foreground active:cursor-grabbing"
      >
        <HugeiconsIcon icon={DragDropVerticalIcon} strokeWidth={1.75} className="size-4" />
      </button>
    </Reorder.Item>
  );
}

function Choices(): ReactElement {
  const { side, setSide, items, isShown, setShown, reorder } = useSidebarNavChoices();
  return (
    <>
      <SidebarSide side={side} onSide={setSide} />
      <Reorder.Group
        axis="y"
        values={items.map((item) => item.id)}
        onReorder={reorder}
        className="-mx-2.5 flex max-h-[min(60vh,32rem)] flex-col overflow-y-auto"
      >
        {items.map((item) => (
          <Row key={item.id} id={item.id} shown={isShown(item)} onShown={(next) => setShown(item.id, next)} />
        ))}
      </Reorder.Group>
    </>
  );
}

/** Which pages stand in the sidebar and in what order. The rest wait behind "More". */
export function EditSidebarDialog(): ReactElement {
  const t = useT();
  const open = useEditSidebarDialog((state) => state.open);
  const setOpen = useEditSidebarDialog((state) => state.setOpen);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogContent className="gap-4 sm:max-w-[min(26rem,calc(100vw-2rem))]">
        <DialogHeader>
          <DialogTitle>{t("shell.editSidebar")}</DialogTitle>
          <DialogDescription>{t("settings.appearance.sidebarNav.description")}</DialogDescription>
        </DialogHeader>
        {/* Mounted on every opening, so it begins on the side the person is on. */}
        <Choices />
        <DialogFooter>
          <Button type="button" onClick={() => setOpen(false)} className="bg-foreground text-background hover:bg-foreground hover:opacity-90">
            {t("common.done")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
