// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

//! Where the desktop keeps its Studio install: `~/.taude/studio`, or the folder picked on the
//! Windows first-run screen, recorded in `~/.taude/desktop_studio_home` and passed to managed
//! children as UNSLOTH_STUDIO_HOME. No pointer file means the default root.
//! The server and installer treat both as a custom root, since their own default is `~/.unsloth/studio`.

use crate::brand::{FORMER_HOME_FOLDER, FORMER_IDENTIFIER, HOME_FOLDER};
use std::fs;
use std::path::{Path, PathBuf};

const POINTER_FILE: &str = "desktop_studio_home";

pub(crate) const STUDIO_HOME_ENV: &str = "UNSLOTH_STUDIO_HOME";

const ASKED_HOME_ENV: &str = "TAUDE_HOME";

/// Marks UNSLOTH_STUDIO_HOME as the desktop's choice; install.ps1 --tauri refuses any other.
pub(crate) const DESKTOP_CHOSEN_HOME_ENV: &str = "UNSLOTH_DESKTOP_CHOSEN_STUDIO_HOME";

/// The app's folder in the user's home, whether or not it exists yet.
pub(crate) fn app_folder(home: &Path) -> PathBuf {
    let used = |folder: &Path| {
        folder.join("studio").exists() || folder.join(POINTER_FILE).exists()
    };
    let (folder, former) = (home.join(HOME_FOLDER), home.join(FORMER_HOME_FOLDER));
    if used(&former) && !used(&folder) {
        former
    } else {
        folder
    }
}

pub(crate) fn default_root_for_home(home: &Path) -> PathBuf {
    app_folder(home).join("studio")
}

fn pointer_path(home: &Path) -> PathBuf {
    app_folder(home).join(POINTER_FILE)
}

/// The folder picked on the first-run screen; a missing, empty or relative pointer means none.
fn picked_root_for_home(home: &Path) -> Option<PathBuf> {
    let text = fs::read_to_string(pointer_path(home)).ok()?;
    let root = PathBuf::from(text.trim());
    if root.as_os_str().is_empty() || !root.is_absolute() {
        return None;
    }
    if same_path(&root, &default_root_for_home(home)) {
        return None;
    }
    Some(root)
}

/// The root to hand to the server and installer, which always need to be told.
pub(crate) fn chosen_root_for_home(home: &Path) -> Option<PathBuf> {
    Some(studio_root_for_home(home))
}

pub(crate) fn studio_root_for_home(home: &Path) -> PathBuf {
    asked_root(std::env::var_os(ASKED_HOME_ENV))
        .or_else(|| picked_root_for_home(home))
        .unwrap_or_else(|| default_root_for_home(home))
}

/// A folder named for this one start: a copy on a stick, or a new version tried beside the old one.
fn asked_root(asked: Option<std::ffi::OsString>) -> Option<PathBuf> {
    asked.map(PathBuf::from).filter(|root| root.is_absolute())
}

/// The files of its projects lie in that folder too. The usual place is Documents.
pub(crate) fn own_projects_folder() -> Option<(&'static str, PathBuf)> {
    const PROJECTS_ENV: &str = "UNSLOTH_STUDIO_PROJECTS_HOME";
    if std::env::var_os(PROJECTS_ENV).is_some() {
        return None;
    }
    asked_root(std::env::var_os(ASKED_HOME_ENV)).map(|root| (PROJECTS_ENV, root.join("files")))
}

/// Such a copy also keeps its own window settings and sign-in, and runs beside the usual one: all of that
/// goes by the app's identifier.
pub(crate) fn identifier(usual: &str) -> String {
    let asked = asked_root(std::env::var_os(ASKED_HOME_ENV));
    let data = dirs::data_local_dir().unwrap_or_default();
    identifier_of(kept_identifier(&data, usual), asked.as_deref())
}

/// The window's settings lie in a folder of this name.
fn kept_identifier<'a>(data: &Path, usual: &'a str) -> &'a str {
    if data.join(FORMER_IDENTIFIER).is_dir() && !data.join(usual).exists() {
        FORMER_IDENTIFIER
    } else {
        usual
    }
}

fn identifier_of(usual: &str, asked: Option<&Path>) -> String {
    let Some(root) = asked else {
        return usual.to_string();
    };
    let text = root.to_string_lossy().replace('/', "\\");
    // FNV-1a: the same folder has to give the same name with every version of the app.
    let mark = text
        .trim_end_matches('\\')
        .to_lowercase()
        .bytes()
        .fold(0xcbf2_9ce4_8422_2325_u64, |sum, byte| {
            (sum ^ u64::from(byte)).wrapping_mul(0x0100_0000_01b3)
        });
    format!("{usual}.at-{mark:016x}")
}

pub(crate) fn studio_root() -> Option<PathBuf> {
    dirs::home_dir().map(|home| studio_root_for_home(&home))
}

pub(crate) fn chosen_root() -> Option<PathBuf> {
    dirs::home_dir().and_then(|home| chosen_root_for_home(&home))
}

fn same_path(left: &Path, right: &Path) -> bool {
    let normalize = |path: &Path| {
        let text = path.to_string_lossy().replace('/', "\\");
        let text = text.trim_end_matches('\\').to_string();
        if cfg!(windows) {
            text.to_lowercase()
        } else {
            text
        }
    };
    normalize(left) == normalize(right)
}

/// `<picked>\studio` for a folder already named Unsloth, else `<picked>\Unsloth\studio`.
pub(crate) fn root_for_picked_folder(picked: &Path) -> PathBuf {
    let named_taude = picked
        .file_name()
        .map(|name| {
            let name = name.to_string_lossy();
            name.eq_ignore_ascii_case("taude") || name.eq_ignore_ascii_case(HOME_FOLDER)
        })
        .unwrap_or(false);
    if named_taude {
        picked.join("studio")
    } else {
        picked.join("Taude").join("studio")
    }
}

/// UNC paths are refused: cmd.exe and the installer's child steps cannot run from one.
pub(crate) fn validate_picked_folder(picked: &Path) -> Result<(), String> {
    if !picked.is_absolute() {
        return Err("Choose a folder on a local drive.".to_string());
    }
    let text = picked.to_string_lossy();
    if text.starts_with("\\\\") && !text.starts_with("\\\\?\\") || text.starts_with("\\\\?\\UNC\\")
    {
        return Err(
            "Network folders are not supported. Choose a folder on a local drive.".to_string(),
        );
    }
    // create_new: never truncates or deletes an existing entry (or link) at the probe name.
    let probe = picked.join(format!(".unsloth-write-probe-{}", std::process::id()));
    fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&probe)
        .map_err(|_| "Taude cannot write to this folder. Choose another folder.".to_string())?;
    let _ = fs::remove_file(&probe);
    Ok(())
}

/// `~/.taude/studio`: the app's own folder, so whatever is in there is its own, also after a broken setup.
pub(crate) fn is_usual_root(root: &Path) -> bool {
    dirs::home_dir().is_some_and(|home| same_path(root, &default_root_for_home(&home)))
}

/// A root that already holds files must be an Unsloth install: uninstall.ps1 removes an owned
/// root whole, so installing into someone else's folder would take their files with it.
pub(crate) fn validate_root(root: &Path) -> Result<(), String> {
    let Ok(entries) = fs::read_dir(root) else {
        return Ok(());
    };
    // The window writes its own log and lock there from its first start on, before anything is installed.
    let own = |name: &str| ["logs", "tauri.log", "tauri.log.1", ".studio-runtime.lock"].contains(&name);
    let mut others = entries.filter(|entry| {
        !entry
            .as_ref()
            .is_ok_and(|entry| own(&entry.file_name().to_string_lossy()))
    });
    if others.next().is_none()
        || root.join(".unsloth-studio-owned").is_file()
        || root.join("share").join("studio.conf").is_file()
        || root.join("unsloth_studio").join(".unsloth-studio-owned").is_file()
    {
        return Ok(());
    }
    Err(format!(
        "{} already contains other files. Choose another folder.",
        root.display()
    ))
}

/// Written to a temporary file and renamed; the default root removes the pointer instead.
pub(crate) fn write_choice_for_home(home: &Path, root: &Path) -> Result<(), String> {
    let pointer = pointer_path(home);
    if same_path(root, &default_root_for_home(home)) {
        return match fs::remove_file(&pointer) {
            Ok(()) => Ok(()),
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(()),
            Err(error) => Err(format!("Could not reset the install location: {error}")),
        };
    }
    let parent = pointer
        .parent()
        .ok_or("Could not resolve the Taude folder.")?;
    fs::create_dir_all(parent)
        .map_err(|error| format!("Could not save the install location: {error}"))?;
    let temp = parent.join(format!("{POINTER_FILE}.tmp-{}", std::process::id()));
    fs::write(&temp, root.to_string_lossy().as_bytes())
        .and_then(|()| fs::rename(&temp, &pointer))
        .map_err(|error| {
            let _ = fs::remove_file(&temp);
            format!("Could not save the install location: {error}")
        })
}

#[derive(Clone, Debug, serde::Serialize)]
pub struct StudioInstallLocation {
    pub path: String,
    pub is_default: bool,
    pub can_change: bool,
}

fn location_for_home(home: &Path, asked: Option<PathBuf>) -> StudioInstallLocation {
    if let Some(root) = asked {
        return StudioInstallLocation {
            path: root.to_string_lossy().into_owned(),
            is_default: false,
            // A choice made here would not count: the one named for this start goes first.
            can_change: false,
        };
    }
    let chosen = picked_root_for_home(home);
    StudioInstallLocation {
        is_default: chosen.is_none(),
        path: chosen
            .unwrap_or_else(|| default_root_for_home(home))
            .to_string_lossy()
            .into_owned(),
        can_change: cfg!(windows),
    }
}

fn home_dir() -> Result<PathBuf, String> {
    dirs::home_dir().ok_or_else(|| "Could not determine home directory".to_string())
}

fn ensure_changeable(install: &crate::install::InstallState) -> Result<(), String> {
    if !cfg!(windows) {
        return Err("Choosing an install location is only available on Windows.".to_string());
    }
    if crate::install::is_install_running(install) {
        return Err("Installation is already running.".to_string());
    }
    if crate::process::find_unsloth_binary().is_some() {
        return Err("Taude is already installed in this location.".to_string());
    }
    Ok(())
}

/// Under the install lock: an install that already has the old root never sees it move.
fn commit_choice(
    install: &crate::install::InstallState,
    home: &Path,
    root: &Path,
) -> Result<(), String> {
    crate::install::while_install_idle(install, || {
        if crate::process::find_unsloth_binary().is_some() {
            return Err("Taude is already installed in this location.".to_string());
        }
        write_choice_for_home(home, root)
    })
}

#[tauri::command]
pub fn studio_install_location() -> Result<StudioInstallLocation, String> {
    Ok(location_for_home(
        &home_dir()?,
        asked_root(std::env::var_os(ASKED_HOME_ENV)),
    ))
}

/// The webview never names a path: the folder comes from the system dialog.
#[tauri::command]
pub async fn choose_studio_install_location(
    webview: tauri::Webview,
    app: tauri::AppHandle,
    install: tauri::State<'_, crate::install::InstallState>,
) -> Result<Option<StudioInstallLocation>, String> {
    use tauri_plugin_dialog::DialogExt;

    crate::native_intents::ensure_main_window(&webview)?;
    ensure_changeable(install.inner())?;
    let (tx, rx) = tokio::sync::oneshot::channel();
    app.dialog()
        .file()
        .set_title("Choose where to install Taude")
        .pick_folder(move |path| {
            let _ = tx.send(path);
        });
    let Some(picked) = rx.await.map_err(|_| "Dialog closed".to_string())? else {
        return Ok(None);
    };
    let picked = picked
        .into_path()
        .map_err(|_| "Choose a folder on a local drive.".to_string())?;
    validate_picked_folder(&picked)?;
    let root = root_for_picked_folder(&picked);
    validate_root(&root)?;
    let home = home_dir()?;
    commit_choice(install.inner(), &home, &root)?;
    Ok(Some(location_for_home(&home, None)))
}

#[tauri::command]
pub fn reset_studio_install_location(
    webview: tauri::Webview,
    install: tauri::State<'_, crate::install::InstallState>,
) -> Result<StudioInstallLocation, String> {
    crate::native_intents::ensure_main_window(&webview)?;
    ensure_changeable(install.inner())?;
    let home = home_dir()?;
    commit_choice(install.inner(), &home, &default_root_for_home(&home))?;
    Ok(location_for_home(&home, None))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_home(name: &str) -> PathBuf {
        let home = std::env::temp_dir().join(format!(
            "unsloth-studio-home-{name}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        fs::create_dir_all(&home).unwrap();
        home
    }

    #[test]
    fn a_folder_named_for_one_start_comes_first_and_must_be_a_full_path() {
        let root = std::env::temp_dir().join("taude-elsewhere");
        assert_eq!(asked_root(Some(root.clone().into())), Some(root));
        assert_eq!(asked_root(Some("elsewhere".into())), None);
        assert_eq!(asked_root(Some("".into())), None);
        assert_eq!(asked_root(None), None);
    }

    #[test]
    fn a_copy_in_a_folder_of_its_own_has_a_name_of_its_own() {
        let usual = "app.taude.desktop";
        let one = identifier_of(usual, Some(Path::new("D:\\Taude")));
        assert_eq!(identifier_of(usual, None), usual);
        assert_ne!(one, usual);
        assert_eq!(one, identifier_of(usual, Some(Path::new("d:/taude/"))));
        assert_ne!(one, identifier_of(usual, Some(Path::new("D:\\Other"))));
    }

    #[test]
    fn what_the_former_name_left_stays_in_use_until_there_is_something_newer() {
        let home = temp_home("former");
        let (now, former) = (home.join(HOME_FOLDER), home.join(FORMER_HOME_FOLDER));
        assert_eq!(app_folder(&home), now);
        fs::create_dir_all(former.join("studio")).unwrap();
        fs::create_dir_all(&now).unwrap();
        assert_eq!(studio_root_for_home(&home), former.join("studio"));
        fs::create_dir_all(now.join("studio")).unwrap();
        assert_eq!(studio_root_for_home(&home), now.join("studio"));

        let usual = "app.taude.desktop";
        assert_eq!(kept_identifier(&home, usual), usual);
        fs::create_dir_all(home.join(FORMER_IDENTIFIER)).unwrap();
        assert_eq!(kept_identifier(&home, usual), FORMER_IDENTIFIER);
        fs::create_dir_all(home.join(usual)).unwrap();
        assert_eq!(kept_identifier(&home, usual), usual);
        fs::remove_dir_all(&home).unwrap();
    }

    #[test]
    fn no_pointer_keeps_the_default_root() {
        let home = temp_home("default");
        assert_eq!(
            studio_root_for_home(&home),
            home.join(HOME_FOLDER).join("studio")
        );
        assert_eq!(picked_root_for_home(&home), None);
        assert_eq!(chosen_root_for_home(&home), Some(default_root_for_home(&home)));
        let location = location_for_home(&home, None);
        assert!(location.is_default);
        // Named for this start: shown as it is, with nothing to change.
        let asked = location_for_home(&home, Some(home.join("stick")));
        assert_eq!(asked.path, home.join("stick").to_string_lossy());
        assert!(!asked.is_default && !asked.can_change);
        fs::remove_dir_all(&home).unwrap();
    }

    #[test]
    fn a_written_choice_is_read_back_and_reset_removes_it() {
        let home = temp_home("choice");
        let custom = home.join("other-drive").join("Taude").join("studio");
        write_choice_for_home(&home, &custom).unwrap();
        assert_eq!(studio_root_for_home(&home), custom);
        assert_eq!(chosen_root_for_home(&home), Some(custom.clone()));
        write_choice_for_home(&home, &custom).unwrap();
        assert_eq!(chosen_root_for_home(&home), Some(custom));

        write_choice_for_home(&home, &default_root_for_home(&home)).unwrap();
        assert!(!pointer_path(&home).exists());
        assert_eq!(picked_root_for_home(&home), None);
        write_choice_for_home(&home, &default_root_for_home(&home)).unwrap();
        fs::remove_dir_all(&home).unwrap();
    }

    #[test]
    fn damaged_pointers_fall_back_to_the_default_root() {
        let home = temp_home("damaged");
        fs::create_dir_all(home.join(HOME_FOLDER)).unwrap();
        for text in ["", "   \n", "relative\\studio"] {
            fs::write(pointer_path(&home), text).unwrap();
            assert_eq!(picked_root_for_home(&home), None, "{text:?}");
            assert_eq!(studio_root_for_home(&home), default_root_for_home(&home));
        }
        let default_text = default_root_for_home(&home).to_string_lossy().into_owned();
        fs::write(pointer_path(&home), format!("{default_text}\n")).unwrap();
        assert_eq!(picked_root_for_home(&home), None);
        fs::remove_dir_all(&home).unwrap();
    }

    #[test]
    fn picked_folders_map_to_a_studio_folder_inside_them() {
        let base = PathBuf::from(if cfg!(windows) {
            "D:\\Apps"
        } else {
            "/mnt/d/Apps"
        });
        assert_eq!(
            root_for_picked_folder(&base),
            base.join("Taude").join("studio")
        );
        assert_eq!(
            root_for_picked_folder(&base.join("Taude")),
            base.join("Taude").join("studio")
        );
        assert_eq!(
            root_for_picked_folder(&base.join("taude")),
            base.join("taude").join("studio")
        );
    }

    #[test]
    fn unwritable_or_relative_folders_are_refused() {
        assert!(validate_picked_folder(Path::new("relative")).is_err());
        let home = temp_home("writable");
        assert!(validate_picked_folder(&home).is_ok());
        assert!(validate_picked_folder(&home.join("missing")).is_err());
        fs::remove_dir_all(&home).unwrap();
    }

    #[test]
    fn a_root_holding_foreign_files_is_refused() {
        let home = temp_home("root");
        let root = home.join("Taude").join("studio");
        assert!(validate_root(&root).is_ok());
        fs::create_dir_all(&root).unwrap();
        assert!(validate_root(&root).is_ok());
        fs::write(root.join("tauri.log"), b"started").unwrap();
        fs::create_dir(root.join("logs")).unwrap();
        fs::write(root.join(".studio-runtime.lock"), b"").unwrap();
        assert!(validate_root(&root).is_ok());
        fs::write(root.join("notes.txt"), b"mine").unwrap();
        assert!(validate_root(&root).is_err());
        fs::write(root.join(".unsloth-studio-owned"), b"").unwrap();
        assert!(validate_root(&root).is_ok());
        fs::remove_dir_all(&home).unwrap();
    }

    #[test]
    fn only_the_folder_in_the_home_is_the_usual_one() {
        let home = dirs::home_dir().unwrap();
        assert!(is_usual_root(&default_root_for_home(&home)));
        assert!(!is_usual_root(&home.join("Documents").join("Taude").join("studio")));
    }

    #[test]
    fn the_write_probe_never_touches_an_existing_file() {
        let home = temp_home("probe");
        let existing = home.join(format!(".unsloth-write-probe-{}", std::process::id()));
        fs::write(&existing, b"keep").unwrap();
        assert!(validate_picked_folder(&home).is_err());
        assert_eq!(fs::read(&existing).unwrap(), b"keep");
        fs::remove_dir_all(&home).unwrap();
    }

    #[cfg(windows)]
    #[test]
    fn network_folders_are_refused() {
        assert!(validate_picked_folder(Path::new(r"\\server\share\models")).is_err());
        assert!(validate_picked_folder(Path::new(r"\\?\UNC\server\share")).is_err());
    }
}
