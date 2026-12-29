// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

//! One chat in a window of its own. The page is the app's, without what surrounds a chat, so it may
//! ask for what a chat needs and for nothing that is about the app: the server, updates, settings.

use std::sync::{Mutex, PoisonError};

use log::warn;
use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

const PREFIX: &str = "chat-";
/// Each window costs memory of its own; nobody reads more chats than this side by side.
const MOST: usize = 8;
const FIRST_SIZE: (f64, f64) = (760.0, 860.0);
const LEAST_SIZE: (f64, f64) = (420.0, 420.0);
/// A page that never says it is ready is shown all the same, or it would be there unseen.
const SHOWN_AFTER: std::time::Duration = std::time::Duration::from_secs(6);

const ALLOWED: &[&str] = &[
    "append_native_file_save_chunk",
    "begin_native_file_save",
    "browser_file_apps",
    "browser_file_local_copy",
    "browser_file_open",
    "browser_file_path",
    "browser_file_reveal",
    "cancel_native_file_save",
    "consume_native_path_token",
    "desktop_auth",
    "desktop_file_picker_elevated",
    "finish_native_file_save",
    "finish_native_file_save_from_url",
    "get_spellcheck_language",
    "linux_system_voice_available",
    "native_path_leases_usable",
    "open_path_token",
    "pick_elevated_files",
    "pick_native_document_folder",
    "read_elevated_file",
    "read_native_attachment_file",
    "read_native_clipboard_png",
    "register_artifact_path",
    "register_native_attachment_path",
    "reveal_main_window",
    "reveal_path_token",
    "save_native_file",
    "save_native_file_from_url",
    "save_native_file_in_directory",
    "start_linux_system_voice",
    "stop_linux_system_voice",
    "terminal_close",
    "terminal_open",
    "terminal_resize",
    "terminal_seen",
    "terminal_write",
];

/// The size the last one was given, for the next one.
static SIZE: Mutex<(f64, f64)> = Mutex::new(FIRST_SIZE);

fn is_chat_id(id: &str) -> bool {
    (1..=64).contains(&id.len())
        && id
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || byte == b'-' || byte == b'_')
}

pub fn is_label(label: &str) -> bool {
    label.strip_prefix(PREFIX).is_some_and(is_chat_id)
}

/// The app's own pages: the main window and the chats beside it, never a page of the web.
pub fn is_ours(label: &str) -> bool {
    label == "main" || is_label(label)
}

pub fn may_call(label: &str, command: &str) -> bool {
    label == "main" || (is_label(label) && ALLOWED.contains(&command))
}

pub fn note_size(window: &tauri::Window) {
    if window.is_maximized().unwrap_or(true) || window.is_minimized().unwrap_or(true) {
        return;
    }
    if let (Ok(size), Ok(scale)) = (window.inner_size(), window.scale_factor()) {
        let size = size.to_logical::<f64>(scale);
        if size.width >= LEAST_SIZE.0 && size.height >= LEAST_SIZE.1 {
            *SIZE.lock().unwrap_or_else(PoisonError::into_inner) = (size.width, size.height);
        }
    }
}

fn to_front(window: &WebviewWindow) {
    let _ = window.show();
    let _ = window.unminimize();
    let _ = window.set_focus();
}

// Async: making a window from a command that blocks the main thread never returns on Windows.
#[tauri::command]
pub async fn open_chat_window(app: AppHandle, chat: String, title: String) -> Result<(), String> {
    if !is_chat_id(&chat) {
        return Err("That is not a chat.".into());
    }
    let label = format!("{PREFIX}{chat}");
    if let Some(window) = app.get_webview_window(&label) {
        to_front(&window);
        return Ok(());
    }
    let open = app.webview_windows();
    if open.keys().filter(|label| is_label(label)).count() >= MOST {
        return Err("too-many".into());
    }
    let (width, height) = *SIZE.lock().unwrap_or_else(PoisonError::into_inner);
    let page = WebviewUrl::App(format!("chat?thread={chat}").into());
    let builder = WebviewWindowBuilder::new(&app, &label, page)
        .title(title.chars().take(200).collect::<String>())
        .inner_size(width, height)
        .min_inner_size(LEAST_SIZE.0, LEAST_SIZE.1)
        .visible(false);
    // As the main window: the system's own buttons on a Mac, ours elsewhere.
    #[cfg(target_os = "macos")]
    let builder = builder
        .title_bar_style(tauri::TitleBarStyle::Overlay)
        .hidden_title(true)
        .traffic_light_position(tauri::LogicalPosition::new(14.0, 24.0));
    #[cfg(not(target_os = "macos"))]
    let builder = builder.decorations(false);
    // Windows that share a profile must be started with the same words.
    #[cfg(windows)]
    let builder = match app
        .config()
        .app
        .windows
        .first()
        .and_then(|main| main.additional_browser_args.as_deref())
    {
        Some(args) => builder.additional_browser_args(args),
        None => builder,
    };
    let window = builder.build().map_err(|error| {
        warn!("Could not open a chat window: {error}");
        error.to_string()
    })?;
    #[cfg(all(windows, not(debug_assertions)))]
    if let Err(error) = crate::guard_windows_page(&window) {
        warn!("Could not set up the keys of a chat window: {error}");
    }
    #[cfg(windows)]
    if let Err(error) = crate::window_visibility::follow(&window) {
        warn!("Could not watch a chat window: {error}");
    }
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(SHOWN_AFTER).await;
        if !window.is_visible().unwrap_or(true) {
            warn!("A chat window took long to load; showing it as it is");
            to_front(&window);
        }
    });
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_the_name_of_a_chat_makes_a_chat_window() {
        assert!(is_label("chat-0b2ba0b0-6dfb-401a-b499-921c3b30f6f6"));
        for label in ["main", "chat-", "chat-a/b", "chat-a b", "unsloth-browser-1", "chat"] {
            assert!(!is_label(label), "{label}");
        }
        assert!(!is_label(&format!("chat-{}", "a".repeat(65))));
    }

    #[test]
    fn a_chat_window_may_do_what_a_chat_needs_and_a_web_page_nothing() {
        assert!(may_call("main", "stop_server"));
        assert!(may_call("chat-1", "save_native_file"));
        for command in ["stop_server", "start_server", "browser_view_show", "set_renderer_activity", "open_chat_window"] {
            assert!(!may_call("chat-1", command), "{command}");
        }
        assert!(!may_call("unsloth-browser-1", "save_native_file"));
        assert!(!may_call("chat-../x", "save_native_file"));
    }

    #[test]
    fn every_allowed_command_exists() {
        let main = include_str!("main.rs");
        for command in ALLOWED {
            assert!(main.contains(&format!("{command},")), "{command}");
        }
    }
}
