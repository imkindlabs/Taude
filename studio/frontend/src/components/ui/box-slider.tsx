// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { cn } from "@/lib/utils";
import { snapSliderToStep } from "@/lib/snap-to-step";
import { type KeyboardEvent, type PointerEvent, type ReactNode, useRef } from "react";
import { type SliderRange, fillOf, keyedValue } from "./box-slider-math";
import { InfoHint } from "./info-hint";

/** Less than this is a click, not a drag. */
const STILL_PX = 3;

interface Hold {
  pointer: number;
  x: number;
  from: number;
  width: number;
  moved: boolean;
  onName: boolean;
}

/**
 * A setting as one box that fills up: name on the left, value on the right. Dragging works anywhere on it. A press on
 * the free part sets that value; on the name it does nothing, so nobody changes a setting by touching its name.
 */
export function BoxSlider({
  label,
  info,
  value,
  min,
  max,
  step,
  disabled,
  valueText,
  children,
  className,
  onValueChange,
  onValueCommit,
  onPointerDown,
  onLostPointerCapture,
}: SliderRange & {
  label: string;
  info?: ReactNode;
  value: number;
  disabled?: boolean;
  /** What is said instead of the number, such as "Off". */
  valueText?: string;
  /** The value on the right, usually a number box. */
  children?: ReactNode;
  className?: string;
  onValueChange?: (value: number[]) => void;
  onValueCommit?: (value: number[]) => void;
  onPointerDown?: (event: { pointerId: number }) => void;
  onLostPointerCapture?: (event: { pointerId: number }) => void;
}) {
  const thumb = useRef<HTMLDivElement>(null);
  const hold = useRef<Hold | null>(null);
  const range = { min, max, step };
  const mirrored = (element: Element) => getComputedStyle(element).direction === "rtl";
  const change = (next: number) => {
    const snapped = snapSliderToStep(next, step, min, max);
    if (snapped !== value) onValueChange?.([snapped]);
    return snapped;
  };
  const under = (event: PointerEvent<HTMLDivElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    const part = Math.min(1, Math.max(0, (event.clientX - box.left) / box.width));
    return min + (mirrored(event.currentTarget) ? 1 - part : part) * (max - min);
  };

  const press = (event: PointerEvent<HTMLDivElement>) => {
    const target = event.target as Element;
    if (disabled || event.button !== 0 || target.closest("input, button")) return;
    event.currentTarget.setPointerCapture(event.pointerId);
    onPointerDown?.(event);
    thumb.current?.focus({ preventScroll: true });
    const onName = target.closest("[data-name]") !== null;
    hold.current = {
      pointer: event.pointerId,
      x: event.clientX,
      // A finger may be about to scroll the panel: it sets a value when it lifts or slides, not when it lands.
      from: !onName && event.pointerType === "mouse" ? change(under(event)) : value,
      width: event.currentTarget.getBoundingClientRect().width,
      moved: false,
      onName,
    };
  };
  const slide = (event: PointerEvent<HTMLDivElement>) => {
    const held = hold.current;
    if (!held || held.pointer !== event.pointerId) return;
    const by = event.clientX - held.x;
    if (!held.moved && Math.abs(by) < STILL_PX) return;
    held.moved = true;
    const part = (mirrored(event.currentTarget) ? -by : by) / held.width;
    change(held.from + part * (max - min));
  };
  const lift = (event: PointerEvent<HTMLDivElement>) => {
    const held = hold.current;
    if (!held || held.pointer !== event.pointerId) return;
    hold.current = null;
    if (!held.moved && !held.onName && event.pointerType !== "mouse") change(under(event));
  };
  const type = (event: KeyboardEvent<HTMLDivElement>) => {
    if (disabled || event.ctrlKey || event.metaKey || event.altKey) return;
    const next = keyedValue(event.key, value, range, event.shiftKey, mirrored(event.currentTarget));
    if (next === null) return;
    event.preventDefault();
    const snapped = change(next);
    if (snapped !== value) onValueCommit?.([snapped]);
  };

  return (
    <div
      data-slot="box-slider"
      data-disabled={disabled || undefined}
      onPointerDown={press}
      onPointerMove={slide}
      onPointerUp={lift}
      onPointerCancel={() => {
        hold.current = null;
      }}
      onLostPointerCapture={onLostPointerCapture}
      // The press moves the focus itself; selecting the name is not wanted.
      onMouseDown={(event) => {
        if (!(event.target as Element).closest("input, button")) event.preventDefault();
      }}
      className={cn("box-slider", className)}
    >
      <div
        ref={thumb}
        role="slider"
        tabIndex={disabled ? -1 : 0}
        aria-label={label}
        aria-valuemin={min}
        aria-valuemax={max}
        aria-valuenow={value}
        aria-valuetext={valueText}
        aria-disabled={disabled || undefined}
        onKeyDown={type}
        className="box-slider-thumb"
      />
      <div aria-hidden={true} className="box-slider-fill" style={{ width: `${fillOf(value, range) * 100}%` }} />
      <span className="flex min-w-0 flex-1 items-center gap-1.5">
        <span data-name="" title={label} className="truncate">
          {label}
        </span>
        {info ? <InfoHint>{info}</InfoHint> : null}
      </span>
      {children}
    </div>
  );
}
