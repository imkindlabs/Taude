// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

//! The server that is packed next to the window. Installing, repairing and updating use this file only: the
//! package index has Unsloth's own server under the same name.

use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::OnceLock;

use tauri::Manager;

const PACKAGE_ENV: &str = "BLEEP_SERVER_PACKAGE";
const FOLDER: &str = "server";
/// Both written by pack_server.py: beside the package, and in the server as it is installed.
const BUILD: &str = "build.txt";
const INSTALLED_BUILD: &str = "studio/bleep-build.txt";
const MISSING: &str =
    "This copy of the app has no server in it, so there is nothing to install. Download the app again.";

static PACKAGE: OnceLock<Option<PathBuf>> = OnceLock::new();

fn find(resources: &Path) -> Option<PathBuf> {
    std::fs::read_dir(resources.join(FOLDER))
        .ok()?
        .flatten()
        .map(|entry| entry.path())
        .find(|path| path.extension().is_some_and(|kind| kind == "whl"))
}

pub fn remember(app: &tauri::AppHandle) {
    let found = app.path().resource_dir().ok().and_then(|dir| find(&dir));
    let _ = PACKAGE.set(found.map(|path| crate::install::plain_path(&path)));
}

/// Tell an install or update which server to install. A build from the source tree installs the tree itself.
pub fn hand_over(cmd: &mut Command) -> Result<(), String> {
    cmd.env_remove(PACKAGE_ENV);
    match PACKAGE.get().and_then(Option::as_ref) {
        Some(package) => {
            cmd.env(PACKAGE_ENV, package);
            Ok(())
        }
        None if cfg!(debug_assertions) => Ok(()),
        None => Err(MISSING.to_string()),
    }
}

fn read_build(file: &Path) -> Option<String> {
    let text = std::fs::read_to_string(file).ok()?;
    Some(text.trim().to_string()).filter(|build| !build.is_empty())
}

/// Whether the server installed there came with another release than this window. One without a mark was
/// installed by hand, from the source, and stays.
pub fn is_another_build(site_packages: &Path) -> bool {
    let Some(package) = PACKAGE.get().and_then(Option::as_ref) else {
        return false;
    };
    differs(package, site_packages)
}

fn differs(package: &Path, site_packages: &Path) -> bool {
    match (
        read_build(&package.with_file_name(BUILD)),
        read_build(&site_packages.join(INSTALLED_BUILD)),
    ) {
        (Some(ours), Some(installed)) => ours != installed,
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn notices_a_server_from_another_release() {
        let dir = std::env::temp_dir().join(format!("bleep-server-build-{}", std::process::id()));
        let package = dir.join("unsloth-1.2.3-py3-none-any.whl");
        std::fs::create_dir_all(dir.join("studio")).unwrap();
        std::fs::write(dir.join(BUILD), "one\n").unwrap();
        assert!(!differs(&package, &dir));
        std::fs::write(dir.join(INSTALLED_BUILD), "one").unwrap();
        assert!(!differs(&package, &dir));
        std::fs::write(dir.join(INSTALLED_BUILD), "two").unwrap();
        assert!(differs(&package, &dir));
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn finds_the_package_and_nothing_else() {
        let dir = std::env::temp_dir().join(format!("bleep-bundled-server-{}", std::process::id()));
        assert_eq!(find(&dir), None);
        std::fs::create_dir_all(dir.join(FOLDER)).unwrap();
        std::fs::write(dir.join(FOLDER).join("README.md"), "").unwrap();
        assert_eq!(find(&dir), None);
        let package = dir.join(FOLDER).join("unsloth-1.2.3-py3-none-any.whl");
        std::fs::write(&package, "").unwrap();
        assert_eq!(find(&dir), Some(package));
        std::fs::remove_dir_all(dir).unwrap();
    }
}
