// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import type { Plugin } from "vite";
import { BRAND_NAME } from "./src/config/brand.ts";
import { TRAINING_ENABLED } from "./src/config/features.ts";

// Upstream writes its product name into a few hundred sentences and 25 languages. Editing each one
// would make every upstream merge a conflict, so the build renames them instead. Only the product is
// renamed: identifiers, HTTP headers, lower-case commands, repo names and true credits stay as they are.

/** Names of upstream's own work, or of the company, which would be false under this app's name. */
const CREDITS = [
  "optimized",
  "optimised",
  "AI",
  "Dynamic",
  "GGUFs?",
  "Docs",
  "on GitHub",
  "team",
  "MTP",
  "quants?",
  "BNB",
  "bnb",
  "models",
];

const PRODUCT = new RegExp(
  // Not inside an identifier, header, path, URL, property or template expression.
  `(?<![\\w$\\-./@\\\\#])Unsloth(?: (?:Studio|Desktop)\\b)?(?![\\w$/\\\\]|-(?![a-z])|\\.\\w|:\\/\\/|\\s*=|\\(|['’]s own quants|\\s+(?:${CREDITS.join("|")})\\b)`,
  "g",
);
/** Names of files a person saves. Only at the start of a string, where no header or event name is. */
const SAVED_FILE =
  /(?<=["'`])(?:unsloth(?=-(?:(?:archived-)?chats|logs|token-usage|bookmarks|preview)\b)|Unsloth(?=_(?:video_)?\$\{))/g;
/** True only of upstream: the hub's filters and badge for what the Unsloth account uploads. */
const ABOUT_UPLOADS = /Verified Unsloth|Latest Unsloth|\["unsloth", "Unsloth"\]|Unsloth['’]s own uploads/;
/** Messages about upstream's own app, such as importing chats from it. The text may be on the next line. */
const ABOUT_UPSTREAM = /^\s*(?:importFromUnsloth|adamw4bitUnsloth)\w*:/;
const LEGAL_LINE = /Copyright|SPDX|All rights reserved/;

export function brandText(text: string, name: string = BRAND_NAME): string {
  const named = text.replace(SAVED_FILE, (old) => (old === "Unsloth" ? name : name.toLowerCase()));
  if (!named.includes("Unsloth")) return named;
  let held = false;
  return named
    .split("\n")
    .map((line) => {
      const about = held || ABOUT_UPSTREAM.test(line);
      held = ABOUT_UPSTREAM.test(line) && line.trimEnd().endsWith(":");
      if (about || ABOUT_UPLOADS.test(line) || !line.includes("Unsloth") || LEGAL_LINE.test(line)) return line;
      const article = /^[aeiou]/i.test(name) ? "an" : "a";
      return line
        .replace(PRODUCT, name)
        .replace(new RegExp(`\\b([Aa])n (?=${name}\\b)`, "g"), (_, first) => first + article.slice(1) + " ");
    })
    .join("\n");
}

const SOURCE_FILE = /\/src\/.*\.tsx?$/;
// startup-messages.ts compares lines the server prints, which keep upstream's wording.
const EXEMPT = /\/src\/(?:config\/brand|components\/tauri\/startup-messages)\.ts$/;

export function brand(): Plugin[] {
  const rename = (code: string, id: string) => {
    const file = id.split("?")[0]?.replaceAll("\\", "/") ?? "";
    if (!SOURCE_FILE.test(file) || EXEMPT.test(file) || file.includes("/node_modules/")) return null;
    // Written out here because the bundler makes a file for every import() it can see, dead or not.
    const next = brandText(code).replace(/\bTRAINING_ENABLED(?=\s*\?)/g, String(TRAINING_ENABLED));
    return next === code ? null : { code: next, map: null };
  };
  return [
    {
      name: "taude:brand",
      enforce: "pre",
      transform: rename,
      transformIndexHtml: (html) => brandText(html),
    },
  ];
}
