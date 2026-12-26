// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

//! What makes this shell its own app rather than a second copy of the one it is built on.

/// Folder in the user's home for the server, chats and settings. Never `.unsloth`: a real Unsloth
/// install on the same PC keeps its own.
pub(crate) const HOME_FOLDER: &str = ".bleep";

/// The server ships inside this app. Upstream's updater would fetch Unsloth's own server from PyPI
/// and drop the folder lock and every other change made here.
pub(crate) const BUNDLED_SERVER: bool = true;

/// Off until there are releases to update to. Turning it on also needs the address in
/// tauri.conf.json and desktop_update_policy.rs, and our own signing key.
pub(crate) const UPDATES_ENABLED: bool = false;
