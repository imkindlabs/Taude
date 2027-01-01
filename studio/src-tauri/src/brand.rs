// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

//! What makes this shell its own app rather than a second copy of the one it is built on.

/// Folder in the user's home for the server, chats and settings. Never `.unsloth`: a real Unsloth
/// install on the same PC keeps its own.
pub(crate) const HOME_FOLDER: &str = ".taude";

/// The same under the name the app had before its first release, and its identifier then. Where only
/// these exist they stay in use: a Python environment does not survive being moved.
pub(crate) const FORMER_HOME_FOLDER: &str = ".bleep";
pub(crate) const FORMER_IDENTIFIER: &str = "app.bleep.desktop";

/// The server ships inside this app. Upstream's updater would fetch Unsloth's own server from PyPI
/// and drop the folder lock and every other change made here.
pub(crate) const BUNDLED_SERVER: bool = true;

/// Whether the app looks for newer releases of itself. A build of your own that turns this off never asks. The
/// address is in tauri.conf.json and desktop_update_policy.rs, beside the key that releases are signed with.
pub(crate) const UPDATES_ENABLED: bool = true;
