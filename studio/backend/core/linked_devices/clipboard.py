# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The text on this computer's clipboard, for the person's other devices.

Nothing is sent on its own: a device asks for it, or hands over its own. What a password manager put there
is marked as private by it, and that is never handed on. Nothing that was copied is kept or written to a log."""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import sys
import threading
import time
from dataclasses import dataclass
from typing import Optional

MOST_LETTERS = 200_000
_TIMEOUT_SECONDS = 5.0
_lock = threading.Lock()


class Busy(Exception):
    """Another program holds the clipboard, or there is none to use."""


@dataclass(frozen = True)
class Clip:
    text: Optional[str] = None
    private: bool = False


# --- Windows -------------------------------------------------------------------------------------

_TEXT = 13
_MOVEABLE = 2
# How password managers say that a text is nobody else's business. The last two count when they say 0.
_PRIVATE = ("ExcludeClipboardContentFromMonitorProcessing", "Clipboard Viewer Ignore")
_PRIVATE_AT_ZERO = ("CanIncludeInClipboardHistory", "CanUploadToCloudClipboard")


class _Windows:
    def __init__(self) -> None:
        import ctypes
        from ctypes import wintypes as w

        self._c = ctypes
        user = self._user = ctypes.WinDLL("user32", use_last_error = True)
        kernel = self._kernel = ctypes.WinDLL("kernel32", use_last_error = True)
        for call, gives, takes in (
            (user.OpenClipboard, w.BOOL, [w.HWND]),
            (user.CloseClipboard, w.BOOL, []),
            (user.EmptyClipboard, w.BOOL, []),
            (user.GetClipboardData, w.HANDLE, [w.UINT]),
            (user.SetClipboardData, w.HANDLE, [w.UINT, w.HANDLE]),
            (user.IsClipboardFormatAvailable, w.BOOL, [w.UINT]),
            (user.RegisterClipboardFormatW, w.UINT, [w.LPCWSTR]),
            (user.GetClipboardSequenceNumber, w.DWORD, []),
            (user.CreateWindowExW, w.HWND, [
                w.DWORD, w.LPCWSTR, w.LPCWSTR, w.DWORD, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                w.HWND, w.HMENU, w.HINSTANCE, w.LPVOID,
            ]),
            (user.DestroyWindow, w.BOOL, [w.HWND]),
            (kernel.GlobalAlloc, w.HGLOBAL, [w.UINT, ctypes.c_size_t]),
            (kernel.GlobalFree, w.HGLOBAL, [w.HGLOBAL]),
            (kernel.GlobalLock, w.LPVOID, [w.HGLOBAL]),
            (kernel.GlobalUnlock, w.BOOL, [w.HGLOBAL]),
            (kernel.GlobalSize, ctypes.c_size_t, [w.HGLOBAL]),
        ):
            call.restype, call.argtypes = gives, takes
        self._private = [user.RegisterClipboardFormatW(name) for name in _PRIVATE]
        self._private_at_zero = [user.RegisterClipboardFormatW(name) for name in _PRIVATE_AT_ZERO]
        self._mark = 0

    def mark(self) -> Optional[int]:
        """That of the last text. A picture that was copied since is no news for the other devices."""
        there = self._user.IsClipboardFormatAvailable
        if there(_TEXT) and not any(map(there, self._private)):
            self._mark = int(self._user.GetClipboardSequenceNumber())
        return self._mark

    def _open(self, window: Optional[int]) -> None:
        # Another program may be at it for a moment.
        for _ in range(20):
            if self._user.OpenClipboard(window):
                return
            time.sleep(0.025)
        raise Busy

    def _bytes(self, kind: int) -> bytes:
        handle = self._user.GetClipboardData(kind)
        at = self._kernel.GlobalLock(handle) if handle else None
        if not at:
            return b""
        try:
            return self._c.string_at(at, self._kernel.GlobalSize(handle))
        finally:
            self._kernel.GlobalUnlock(handle)

    def read(self) -> Clip:
        there = self._user.IsClipboardFormatAvailable
        self._open(None)
        try:
            if any(map(there, self._private)) or any(
                there(kind) and self._bytes(kind)[:4] == b"\0\0\0\0" for kind in self._private_at_zero
            ):
                return Clip(private = True)
            if not there(_TEXT):
                return Clip()
            return Clip(self._bytes(_TEXT).decode("utf-16-le", "replace").split("\0", 1)[0])
        finally:
            self._user.CloseClipboard()

    def write(self, text: str) -> None:
        raw = (text.replace("\r\n", "\n").replace("\n", "\r\n") + "\0").encode("utf-16-le", "replace")
        # Without a window of its own the clipboard belongs to nobody and takes nothing. This one is never shown.
        window = self._user.CreateWindowExW(0, "STATIC", None, 0, 0, 0, 0, 0, None, None, None, None)
        if not window:
            raise Busy
        try:
            self._open(window)
            try:
                block = self._kernel.GlobalAlloc(_MOVEABLE, len(raw))
                at = self._kernel.GlobalLock(block) if block else None
                if not at:
                    raise Busy
                self._c.memmove(at, raw, len(raw))
                self._kernel.GlobalUnlock(block)
                self._user.EmptyClipboard()
                if not self._user.SetClipboardData(_TEXT, block):
                    self._kernel.GlobalFree(block)
                    raise Busy
            finally:
                self._user.CloseClipboard()
        finally:
            self._user.DestroyWindow(window)


# --- Mac and Linux -------------------------------------------------------------------------------


def _run(command: list[str], text: Optional[str] = None) -> str:
    try:
        done = subprocess.run(
            command, input = None if text is None else text.encode(), capture_output = text is None,
            stdout = None if text is None else subprocess.DEVNULL, stderr = None if text is None else subprocess.DEVNULL,
            timeout = _TIMEOUT_SECONDS, env = {**os.environ, "LC_CTYPE": "UTF-8"}, check = False,
        )
    except (OSError, subprocess.SubprocessError) as problem:
        raise Busy from problem
    if text is not None and done.returncode:
        raise Busy
    return (done.stdout or b"").decode("utf-8", "replace") if not done.returncode else ""


class _Mac:
    _LOOK = (
        'ObjC.import("AppKit"); const board = $.NSPasteboard.generalPasteboard;'
        'const text = board.stringForType("public.utf8-plain-text");'
        "JSON.stringify({types: ObjC.deepUnwrap(board.types) || [], text: text.isNil() ? null : ObjC.unwrap(text)})"
    )
    _PRIVATE = frozenset(("org.nspasteboard.ConcealedType", "org.nspasteboard.TransientType", "com.agilebits.onepassword"))

    def mark(self) -> Optional[int]:
        return None

    def read(self) -> Clip:
        try:
            told = json.loads(_run(["osascript", "-l", "JavaScript", "-e", self._LOOK]))
        except ValueError as problem:
            raise Busy from problem
        return Clip(private = True) if self._PRIVATE & set(told["types"]) else Clip(told["text"])

    def write(self, text: str) -> None:
        _run(["pbcopy"], text)


class _Linux:
    def __init__(self, wayland: bool) -> None:
        self._wayland = wayland

    def mark(self) -> Optional[int]:
        return None

    def read(self) -> Clip:
        kinds = _run(["wl-paste", "--list-types"] if self._wayland else ["xclip", "-selection", "clipboard", "-o", "-t", "TARGETS"])
        if "x-kde-passwordManagerHint" in kinds:
            return Clip(private = True)
        if not any(kind in kinds for kind in ("text/plain", "UTF8_STRING", "STRING")):
            return Clip()
        return Clip(_run(["wl-paste", "--no-newline"] if self._wayland else ["xclip", "-selection", "clipboard", "-o"]))

    def write(self, text: str) -> None:
        _run(["wl-copy"] if self._wayland else ["xclip", "-selection", "clipboard", "-i"], text)


_board: object = None


def _find() -> object:
    """This computer's clipboard, or False on a machine without a screen."""
    if sys.platform == "win32":
        return _Windows()
    if sys.platform == "darwin":
        return _Mac()
    if os.environ.get("WAYLAND_DISPLAY") and shutil.which("wl-copy"):
        return _Linux(wayland = True)
    if os.environ.get("DISPLAY") and shutil.which("xclip"):
        return _Linux(wayland = False)
    return False


def _get():
    global _board
    with _lock:
        if _board is None:
            _board = _find()
    if not _board:
        raise Busy
    return _board


# --- For everybody -------------------------------------------------------------------------------


def available() -> bool:
    try:
        return bool(_get())
    except Busy:
        return False


def mark() -> Optional[int]:
    """Another number each time a text was copied, where the system counts that."""
    try:
        return _get().mark()
    except Busy:
        return None


def read() -> Clip:
    board = _get()
    with _lock:
        clip = board.read()
    return Clip(clip.text or None, clip.private)


def write(text: str) -> None:
    board = _get()
    with _lock:
        board.write(text)
