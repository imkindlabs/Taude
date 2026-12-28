// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { snapToStep } from "@/lib/snap-to-step";
import { normalizeTypedNumber } from "@/lib/typed-number";
import { cn } from "@/lib/utils";
import {
  forwardRef,
  useEffect,
  useImperativeHandle,
  useRef,
  useState,
} from "react";

function sanitizeNumeric(raw: string, allowNegative: boolean): string {
  const sign = allowNegative && raw.startsWith("-") ? "-" : "";
  return `${sign}${raw.replace(/[^\d.,]/g, "")}`;
}

export type NumericValueInputHandle = {
  commit: () => number | null;
};

export const NumericValueInput = forwardRef<
  NumericValueInputHandle,
  {
    value: number;
    min?: number;
    max?: number;
    step: number;
    onChange: (v: number) => void;
    displayValue?: string;
    // Formats the value itself for display; unlike displayValue it is no placeholder, so isEdit ignores it.
    formatValue?: (v: number) => string;
    derived?: boolean;
    className?: string;
    ariaLabel?: string;
    size?: number;
    disabled?: boolean;
    fixedWidth?: boolean;
    // Focus opens an empty editor (showing placeholder) instead of String(value): value is only a stand-in.
    emptyOnFocus?: boolean;
    placeholder?: string;
  }
>(function NumericValueInput(
  {
    value,
    min,
    max,
    step,
    onChange,
    displayValue,
    formatValue,
    derived = false,
    className,
    ariaLabel,
    size: sizeAttr,
    disabled = false,
    fixedWidth = false,
    emptyOnFocus = false,
    placeholder,
  },
  ref,
) {
  const [focused, setFocused] = useState(false);
  const [draft, setDraft] = useState("");
  const cancelBlurCommitRef = useRef(false);
  const draftRef = useRef("");
  const dirtyRef = useRef(false);
  // Same-click Load: blur commits and clears dirtyRef before onClick while parent `value` is stale,
  // so keep the blur result for one imperative commit().
  const lastBlurCommittedRef = useRef<number | null>(null);

  // Valid only within the gesture that set it; clear on every render, since a Reset may not change value.
  useEffect(() => {
    lastBlurCommittedRef.current = null;
  });

  const isEdit = (final: number) =>
    final !== value || displayValue != null || derived;

  const commitDraft = (typed: string): number | null => {
    const raw = normalizeTypedNumber(typed, Number.isInteger(step));
    const parsed = Number.parseFloat(raw);
    if (!Number.isFinite(parsed)) {
      return null;
    }
    // Committing the shown number means that number, even off the control's grid.
    const shown = parsed === value;
    if (shown && ((max != null && parsed > max) || (min != null && parsed < min))) {
      return null;
    }
    const final = shown ? parsed : snapToStep(parsed, step, min, max);
    if (isEdit(final)) {
      onChange(final);
    }
    return final;
  };

  useImperativeHandle(
    ref,
    () => ({
      commit: () => {
        if (dirtyRef.current) {
          const raw = draftRef.current;
          const final = commitDraft(raw);
          dirtyRef.current = false;
          lastBlurCommittedRef.current = null;
          if (final == null) {
            draftRef.current = String(value);
          }
          if (focused) {
            setFocused(false);
          }
          // Same gate as the blur bridge: an unchanged number is no pin.
          return final != null && isEdit(final) ? final : null;
        }
        const blurCommitted = lastBlurCommittedRef.current;
        if (blurCommitted != null) {
          lastBlurCommittedRef.current = null;
          if (focused) {
            setFocused(false);
          }
          return blurCommitted;
        }
        if (focused) {
          setFocused(false);
        }
        return null;
      },
    }),
    [derived, displayValue, draft, focused, max, min, onChange, step, value],
  );

  const displayed = focused ? draft : (displayValue ?? formatValue?.(value) ?? String(value));

  return (
    <input
      type="text"
      inputMode="decimal"
      disabled={disabled}
      size={sizeAttr}
      style={
        fixedWidth
          ? undefined
          : {
              boxSizing: "content-box",
              width: `calc(${Math.max(displayed.length, 4)}ch + 2px)`,
            }
      }
      value={displayed}
      placeholder={placeholder}
      aria-label={ariaLabel}
      onFocus={(e) => {
        cancelBlurCommitRef.current = false;
        dirtyRef.current = false;
        lastBlurCommittedRef.current = null;
        const next = emptyOnFocus ? "" : String(value);
        draftRef.current = next;
        setDraft(next);
        setFocused(true);
        const target = e.currentTarget;
        requestAnimationFrame(() => {
          // Only while focused: select() focuses a blurred input in Chrome, so two inputs would steal focus
          // from each other every frame.
          if (document.activeElement === target) target.select();
        });
      }}
      onBlur={() => {
        if (cancelBlurCommitRef.current) {
          cancelBlurCommitRef.current = false;
          lastBlurCommittedRef.current = null;
        } else if (dirtyRef.current) {
          const final = commitDraft(draftRef.current);
          dirtyRef.current = false;
          if (final == null) {
            draftRef.current = String(value);
            lastBlurCommittedRef.current = null;
          } else {
            draftRef.current = String(final);
            // Only bridge when the blur dispatched onChange, else a stale pin survives Reset and recreates the override.
            lastBlurCommittedRef.current = isEdit(final) ? final : null;
          }
        }
        setFocused(false);
      }}
      onChange={(e) => {
        dirtyRef.current = true;
        lastBlurCommittedRef.current = null;
        const next = sanitizeNumeric(e.target.value, (min ?? 0) < 0);
        draftRef.current = next;
        setDraft(next);
      }}
      onKeyDown={(e) => {
        if (e.key === "Enter") {
          e.currentTarget.blur();
        } else if (e.key === "Escape") {
          cancelBlurCommitRef.current = true;
          dirtyRef.current = false;
          lastBlurCommittedRef.current = null;
          const next = emptyOnFocus ? "" : String(value);
          draftRef.current = next;
          setDraft(next);
          e.currentTarget.blur();
        }
      }}
      className={cn(className)}
    />
  );
});
