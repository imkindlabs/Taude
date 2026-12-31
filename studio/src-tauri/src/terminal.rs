// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

//! The terminal tab: the person's own shell. Only the main window can call these commands, so
//! neither a model nor a linked device can type here.

use portable_pty::{native_pty_system, ChildKiller, CommandBuilder, MasterPty, PtySize};
use std::collections::HashMap;
use std::io::{Read, Write};
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::{Arc, Condvar, LazyLock, Mutex, MutexGuard, PoisonError};
use tauri::ipc::{Channel, InvokeResponseBody};

/// Output the window has not drawn yet. A command that prints without end waits instead of filling the memory.
const UNSEEN_MAX: usize = 1024 * 1024;

#[derive(Default)]
struct Flow {
    unseen: Mutex<(usize, bool)>,
    moved: Condvar,
}

impl Flow {
    fn sent(&self, bytes: usize) {
        let mut state = held(&self.unseen);
        state.0 += bytes;
        while state.0 > UNSEEN_MAX && !state.1 {
            state = self
                .moved
                .wait(state)
                .unwrap_or_else(PoisonError::into_inner);
        }
    }

    fn seen(&self, bytes: usize) {
        let mut state = held(&self.unseen);
        state.0 = state.0.saturating_sub(bytes);
        self.moved.notify_all();
    }

    fn end(&self) {
        held(&self.unseen).1 = true;
        self.moved.notify_all();
    }
}

struct Shell {
    master: Mutex<Box<dyn MasterPty + Send>>,
    input: Mutex<Box<dyn Write + Send>>,
    killer: Mutex<Box<dyn ChildKiller + Send + Sync>>,
    flow: Arc<Flow>,
}

static SHELLS: LazyLock<Mutex<HashMap<u32, Arc<Shell>>>> = LazyLock::new(Mutex::default);
static NEXT: AtomicU32 = AtomicU32::new(1);

fn held<T>(lock: &Mutex<T>) -> MutexGuard<'_, T> {
    lock.lock().unwrap_or_else(PoisonError::into_inner)
}

fn shell(id: u32) -> Result<Arc<Shell>, String> {
    held(&SHELLS)
        .get(&id)
        .cloned()
        .ok_or_else(|| "This terminal has ended".to_string())
}

fn size(cols: u16, rows: u16) -> PtySize {
    PtySize {
        cols: cols.clamp(2, 1000),
        rows: rows.clamp(1, 1000),
        pixel_width: 0,
        pixel_height: 0,
    }
}

/// PowerShell starts in a folder written the plain way only.
fn plain(folder: &str) -> &str {
    match folder.strip_prefix(r"\\?\") {
        Some(rest) if !rest.starts_with("UNC\\") => rest,
        _ => folder,
    }
}

#[cfg(windows)]
fn program() -> CommandBuilder {
    let newer = std::env::var_os("PATH")
        .and_then(|path| {
            std::env::split_paths(&path)
                .map(|folder| folder.join("pwsh.exe"))
                .find(|file| file.is_file())
        })
        .unwrap_or_else(|| PathBuf::from("powershell.exe"));
    let mut command = CommandBuilder::new(newer);
    command.arg("-NoLogo");
    command
}

#[cfg(not(windows))]
fn program() -> CommandBuilder {
    CommandBuilder::new_default_prog()
}

/// What Taude was started with is not the shell's business.
fn is_ours(name: &str) -> bool {
    ["TAUDE_", "UNSLOTH_", "WEBVIEW2_", "TAURI_", "WEBKIT_"]
        .iter()
        .any(|start| name.starts_with(start))
        || (cfg!(target_os = "linux")
            && std::env::var_os("APPIMAGE").is_some()
            && ["LD_LIBRARY_PATH", "PYTHONHOME", "PYTHONPATH"].contains(&name))
}

/// Whoever started Taude may have told it to ignore Ctrl+C, which programs hand down: nothing in the
/// terminal could be stopped then.
#[cfg(windows)]
fn let_ctrl_c_through() {
    // SAFETY: without a handler the call only clears that flag of this process.
    unsafe { windows_sys::Win32::System::Console::SetConsoleCtrlHandler(None, 0) };
}

#[cfg(not(windows))]
fn let_ctrl_c_through() {}

fn command(folder: Option<&str>) -> CommandBuilder {
    let mut command = program();
    for (name, _) in std::env::vars_os() {
        if name.to_str().is_some_and(is_ours) {
            command.env_remove(name);
        }
    }
    command.env("TERM", "xterm-256color");
    command.env("COLORTERM", "truecolor");
    command.env("TERM_PROGRAM", "Taude");
    // A Mac gives an app no language, and a shell without one breaks every letter beyond plain English.
    if cfg!(target_os = "macos")
        && ["LANG", "LC_ALL", "LC_CTYPE"].iter().all(|name| std::env::var_os(name).is_none())
    {
        command.env("LANG", "en_US.UTF-8");
    }
    let start = folder
        .map(plain)
        .map(PathBuf::from)
        .filter(|folder| folder.is_dir())
        .or_else(dirs::home_dir);
    if let Some(start) = start {
        command.cwd(start);
    }
    command
}

fn open(
    folder: Option<&str>,
    at: PtySize,
    output: impl Fn(Vec<u8>) + Send + 'static,
) -> Result<u32, String> {
    let pair = native_pty_system()
        .openpty(at)
        .map_err(|error| error.to_string())?;
    let_ctrl_c_through();
    let mut child = pair
        .slave
        .spawn_command(command(folder))
        .map_err(|error| error.to_string())?;
    drop(pair.slave);
    let mut reader = pair
        .master
        .try_clone_reader()
        .map_err(|error| error.to_string())?;
    let input = pair
        .master
        .take_writer()
        .map_err(|error| error.to_string())?;
    let id = NEXT.fetch_add(1, Ordering::Relaxed);
    let flow = Arc::new(Flow::default());
    held(&SHELLS).insert(
        id,
        Arc::new(Shell {
            master: Mutex::new(pair.master),
            input: Mutex::new(input),
            killer: Mutex::new(child.clone_killer()),
            flow: flow.clone(),
        }),
    );
    std::thread::spawn(move || {
        let mut part = [0u8; 32 * 1024];
        while let Ok(count) = reader.read(&mut part) {
            if count == 0 {
                break;
            }
            output(part[..count].to_vec());
            flow.sent(count);
        }
        // Nothing more: the shell has ended.
        output(Vec::new());
    });
    std::thread::spawn(move || {
        let _ = child.wait();
        // Windows keeps the pipe open until the terminal itself is let go of.
        if let Some(shell) = held(&SHELLS).remove(&id) {
            shell.flow.end();
        }
    });
    Ok(id)
}

/// Bytes arrive on `output`; an empty message says that the shell has ended.
#[tauri::command(async)]
pub fn terminal_open(
    folder: Option<String>,
    cols: u16,
    rows: u16,
    output: Channel<InvokeResponseBody>,
) -> Result<u32, String> {
    open(folder.as_deref(), size(cols, rows), move |bytes| {
        let _ = output.send(InvokeResponseBody::Raw(bytes));
    })
}

#[tauri::command(async)]
pub fn terminal_write(id: u32, text: String) -> Result<(), String> {
    let shell = shell(id)?;
    let mut input = held(&shell.input);
    input
        .write_all(text.as_bytes())
        .and_then(|()| input.flush())
        .map_err(|error| error.to_string())
}

#[tauri::command(async)]
pub fn terminal_seen(id: u32, bytes: usize) {
    if let Ok(shell) = shell(id) {
        shell.flow.seen(bytes);
    }
}

#[tauri::command(async)]
pub fn terminal_resize(id: u32, cols: u16, rows: u16) -> Result<(), String> {
    let shell = shell(id)?;
    let master = held(&shell.master);
    master
        .resize(size(cols, rows))
        .map_err(|error| error.to_string())
}

/// Without an id every shell: the page was loaded anew and knows none of them.
#[tauri::command(async)]
pub fn terminal_close(id: Option<u32>) {
    let ending: Vec<Arc<Shell>> = held(&SHELLS)
        .iter()
        .filter(|(known, _)| id.is_none_or(|id| id == **known))
        .map(|(_, shell)| shell.clone())
        .collect();
    for shell in ending {
        shell.flow.end();
        let _ = held(&shell.killer).kill();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::mpsc;
    use std::time::{Duration, Instant};

    fn read_until(from: &mpsc::Receiver<Vec<u8>>, id: u32, wanted: &str) -> String {
        let mut all = String::new();
        let end = Instant::now() + Duration::from_secs(40);
        while Instant::now() < end && !all.contains(wanted) {
            let Ok(part) = from.recv_timeout(Duration::from_secs(1)) else {
                continue;
            };
            if part.is_empty() {
                all.push_str("<ended>");
                break;
            }
            terminal_seen(id, part.len());
            let text = String::from_utf8_lossy(&part).into_owned();
            // The question a terminal must answer, or Windows waits for it before the shell starts.
            if text.contains("\u{1b}[6n") {
                let _ = terminal_write(id, "\u{1b}[1;1R".into());
            }
            all.push_str(&text);
        }
        all
    }

    #[test]
    fn a_shell_starts_in_the_folder_answers_and_ends() {
        let folder = tempfile::Builder::new()
            .prefix("terminal-here")
            .tempdir()
            .unwrap();
        let (out, from) = mpsc::channel();
        let id = open(folder.path().to_str(), size(200, 30), move |bytes| {
            let _ = out.send(bytes);
        })
        .unwrap();
        let sum = if cfg!(windows) {
            "$(40+2)"
        } else {
            "$((40+2))"
        };
        terminal_write(id, format!("echo \"sum {sum}\"\r")).unwrap();
        let seen = read_until(&from, id, "sum 42");
        assert!(seen.contains("sum 42"), "{seen:?}");
        assert!(seen.contains("terminal-here") || !cfg!(windows), "{seen:?}");
        terminal_resize(id, 90, 20).unwrap();
        terminal_write(id, "exit\r".into()).unwrap();
        assert!(read_until(&from, id, "<never>").ends_with("<ended>"));
        assert!(terminal_write(id, "x".into()).is_err());
    }

    #[cfg(windows)]
    #[test]
    fn ctrl_c_stops_a_command_however_taude_was_started() {
        // SAFETY: sets the flag that `open` has to clear.
        unsafe { windows_sys::Win32::System::Console::SetConsoleCtrlHandler(None, 1) };
        let (out, from) = mpsc::channel();
        let id = open(None, size(200, 30), move |bytes| {
            let _ = out.send(bytes);
        })
        .unwrap();
        terminal_write(id, "ping -t 127.0.0.1\r".into()).unwrap();
        let seen = read_until(&from, id, "TTL=");
        assert!(seen.contains("TTL="), "{seen:?}");
        terminal_write(id, "\u{3}".into()).unwrap();
        std::thread::sleep(Duration::from_millis(500));
        terminal_write(id, "echo \"sum $(40+2)\"\r".into()).unwrap();
        let seen = read_until(&from, id, "sum 42");
        terminal_close(Some(id));
        assert!(seen.contains("sum 42"), "{seen:?}");
    }

    #[test]
    fn closing_ends_a_shell_that_nobody_reads() {
        let (out, from) = mpsc::channel();
        let id = open(None, size(80, 24), move |bytes| {
            let _ = out.send(bytes);
        })
        .unwrap();
        terminal_close(Some(id));
        let end = Instant::now() + Duration::from_secs(20);
        while shell(id).is_ok() && Instant::now() < end {
            std::thread::sleep(Duration::from_millis(50));
        }
        assert!(shell(id).is_err());
        assert!(from.iter().any(|part| part.is_empty()));
    }

    #[test]
    fn a_flood_waits_for_the_window() {
        let flow = Arc::new(Flow::default());
        flow.sent(UNSEEN_MAX);
        let other = flow.clone();
        let waiting = std::thread::spawn(move || other.sent(10));
        std::thread::sleep(Duration::from_millis(80));
        assert!(!waiting.is_finished());
        flow.seen(UNSEEN_MAX);
        waiting.join().unwrap();
        flow.sent(UNSEEN_MAX - 10);
        let other = flow.clone();
        let waiting = std::thread::spawn(move || other.sent(10));
        flow.end();
        waiting.join().unwrap();
    }

    #[test]
    fn a_shell_does_not_see_what_taude_was_started_with() {
        assert!(
            is_ours("TAUDE_HOME")
                && is_ours("UNSLOTH_STUDIO_HOME")
                && is_ours("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS")
        );
        assert!(!is_ours("PATH") && !is_ours("HOME") && !is_ours("USERPROFILE"));
        assert_eq!(plain(r"\\?\C:\shop"), r"C:\shop");
        assert_eq!(plain(r"\\?\UNC\nas\shop"), r"\\?\UNC\nas\shop");
        assert_eq!(plain("/home/me/shop"), "/home/me/shop");
    }
}
