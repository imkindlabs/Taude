// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { type ReactNode, type Ref, createContext, useContext } from "react";
import { BoxSlider } from "@/components/ui/box-slider";
import { InfoHint } from "@/components/ui/info-hint";
import { Slider } from "@/components/ui/slider";
import { useSliderDraft } from "@/hooks/use-slider-draft";
import {
  NumericValueInput,
  type NumericValueInputHandle,
} from "./numeric-value-input";

const LABEL_CLASS =
  "min-w-0 truncate text-ui-13 font-medium leading-[1.25] tracking-nav text-foreground";
export const GpuSliderStackedContext = createContext(true);

const NUMBER_INPUT_CLASS =
  "panel-field h-8 w-[calc(84px*var(--ui-space-scale,1))] shrink-0";

export function AdvancedGpuSlider({
  label,
  value,
  min,
  max,
  onChange,
  onDraft,
  format,
  info,
  inputRef,
  step = 1,
  disabled = false,
}: {
  label: string;
  value: number;
  min: number;
  max: number;
  onChange: (value: number) => void;
  onDraft?: (value: number | null) => void;
  format?: (value: number) => string | undefined;
  info?: ReactNode;
  inputRef?: Ref<NumericValueInputHandle>;
  step?: number;
  disabled?: boolean;
}) {
  const stacked = useContext(GpuSliderStackedContext);
  const { draft, sliderProps } = useSliderDraft(value, onChange, onDraft);
  const shown = draft ?? value;
  const input = (
    <NumericValueInput
      ref={inputRef}
      value={shown}
      min={min}
      max={max}
      step={step}
      onChange={onChange}
      displayValue={format?.(shown)}
      ariaLabel={label}
      className={stacked ? "panel-number-input" : NUMBER_INPUT_CLASS}
      fixedWidth={!stacked}
      size={stacked ? 4 : 8}
      disabled={disabled}
    />
  );
  if (stacked) {
    return (
      <BoxSlider
        label={label}
        info={info}
        min={min}
        max={max}
        step={step}
        disabled={disabled}
        valueText={format?.(shown)}
        {...sliderProps}
        value={shown}
      >
        {input}
      </BoxSlider>
    );
  }
  return (
    <div className="config-row flex min-h-8 items-center">
      <div className="relative flex shrink-0 items-center">
        <span className={LABEL_CLASS}>{label}</span>
        {info && (
          <span className="absolute left-full ml-1.5 flex items-center">
            <InfoHint>{info}</InfoHint>
          </span>
        )}
      </div>
      <Slider
        min={min}
        max={max}
        step={step}
        {...sliderProps}
        aria-label={label}
        disabled={disabled}
        className="ml-12 mr-7 min-w-0 flex-1"
      />
      <div className="ml-auto flex shrink-0 items-center">{input}</div>
    </div>
  );
}
