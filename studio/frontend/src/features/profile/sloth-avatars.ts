// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

// The bat's good and evil side, drawn by brand/make.py; publicAssetUrl for subpaths.
const LOOKS = ["hello", "smile", "look", "yawn", "typing", "peek", "sorry", "startled", "asleep"];

export const SLOTH_AVATARS: readonly string[] = ["", "evil-"].flatMap((side) =>
  LOOKS.map((look) => `bat/${side}${look}.webp`),
);

/** People may still have chosen a picture of the mascot that was here before the bat. */
const FORMER: Record<string, string> = {
  work: "typing", push: "typing", think: "look", search: "look", remember: "look", sleep: "asleep", poke: "startled", munch: "yawn",
  talk: "smile", done: "smile", dance: "smile", approve: "smile", rude: "evil-smile", yell: "evil-yawn", uncensor: "evil-hello", fuse: "evil-look", snip: "evil-peek",
};

export const currentAvatar = (url: string): string =>
  url.replace(/(^|\/)bleep\/(\w+)\.webp$/, (_, before: string, pose: string) => `${before}bat/${FORMER[pose] ?? "hello"}.webp`);
