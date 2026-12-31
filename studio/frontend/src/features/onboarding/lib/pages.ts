// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// Import-free so node:test can load it.

export const ONBOARDING_PAGES = ["welcome", "look", "done"] as const;

export type OnboardingPageId = (typeof ONBOARDING_PAGES)[number];

const BOOKENDS: ReadonlySet<OnboardingPageId> = new Set(["welcome", "done"]);

export type OnboardingRecord = {
  saved: boolean;
  pages: string[];
  completedAt: number | null;
  hasHistory: boolean;
};

export type OnboardingDecision =
  | { kind: "show"; pages: OnboardingPageId[] }
  | { kind: "adopt" }
  | { kind: "none" };

export function decideOnboarding(record: OnboardingRecord): OnboardingDecision {
  if (!record.saved) {
    return record.hasHistory
      ? { kind: "adopt" }
      : { kind: "show", pages: [...ONBOARDING_PAGES] };
  }
  const seen = new Set(record.pages);
  const unseen = ONBOARDING_PAGES.filter(
    (page) => !BOOKENDS.has(page) && !seen.has(page),
  );
  if (unseen.length === 0) {
    return { kind: "none" };
  }
  const pages: OnboardingPageId[] = seen.has("welcome") ? [] : ["welcome"];
  return { kind: "show", pages: [...pages, ...unseen, "done"] };
}

// Playwright and WebDriver test fresh accounts; an auto-opened modal would cover every page they drive.
export function isAutomated(nav: { webdriver?: boolean } | undefined): boolean {
  return nav?.webdriver === true;
}

export function greetingName(displayName: string): string {
  return displayName.trim().split(/\s+/)[0] ?? "";
}

/** "NVIDIA GeForce RTX 5060 Laptop GPU" is "RTX 5060" to the one who bought it. */
export function shortCardName(name: string): string {
  return name.replace(/\((?:R|TM)\)|\b(?:NVIDIA|GeForce|AMD|Radeon(?= RX)|Intel|Laptop|Mobile|GPU|Graphics)\b/gi, "").replace(/\s+/g, " ").trim() || name;
}
