// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// The one place the app's name lives. vite-plugin-brand.ts reads it at build time, so this file must
// stay free of imports. Rust and the installer read the name from src-tauri/tauri.conf.json.

export const BRAND_NAME = "Taude";
/** Lower-case wordmark beside the logo. */
export const BRAND_WORDMARK = "taude";
/** The project this app is built on. Split so the build-time rename never touches the credit. */
export const UPSTREAM_NAME = ["Un", "sloth"].join("");
export const UPSTREAM_SOURCE_URL = "https://github.com/unslothai/unsloth";
/** This app's own source, shown in Settings > About as AGPL section 13 asks. Releases and reports are there too. */
export const BRAND_SOURCE_URL = "https://github.com/imkindlabs/Taude" as string;
