# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The shared clipboard. No test touches the one of the person who runs it: most use a pretend one, and the
real Windows calls work in a window station of their own, which has its own clipboard."""

import asyncio
import json
import subprocess
import sys
from pathlib import Path

import pytest
from fastapi import HTTPException

from core.linked_devices import access, clipboard, link, overview
from routes import computers as far_routes
from routes import linked_devices as routes

BACKEND = Path(__file__).resolve().parents[1]
FULL = {"id": "1" * 16, "name": "Pixel", "level": "full"}


class Board:
    def __init__(self, text = None, private = False):
        self.clip, self.count, self.busy = clipboard.Clip(text, private), 7, False

    def mark(self):
        return self.count

    def read(self):
        if self.busy:
            raise clipboard.Busy
        return self.clip

    def write(self, text):
        if self.busy:
            raise clipboard.Busy
        self.clip, self.count = clipboard.Clip(text), self.count + 1


@pytest.fixture
def board(monkeypatch):
    settings = {"clipboard": True, "on": True, "away": False}
    monkeypatch.setattr(link, "saved", lambda: dict(settings))
    board = Board("copied here")
    board.settings = settings
    monkeypatch.setattr(clipboard, "_board", board)
    return board


def refused(work):
    with pytest.raises(HTTPException) as caught:
        work()
    told = caught.value.detail
    return caught.value.status_code, told["code"] if isinstance(told, dict) else told


def test_a_device_reads_and_replaces_it(board):
    assert routes.read_clipboard(FULL) == {"text": "copied here", "private": False, "mark": 7}
    assert routes.write_clipboard(routes.ClipboardText(text = "from the phone"), FULL) == {"mark": 8}
    assert board.clip.text == "from the phone"


def test_nobody_gets_anything_while_it_is_off(board):
    board.settings["clipboard"] = False
    assert refused(lambda: routes.read_clipboard(FULL)) == (403, "clipboard_off")
    assert refused(lambda: routes.write_clipboard(routes.ClipboardText(text = "x"), FULL)) == (403, "clipboard_off")
    assert board.clip.text == "copied here"
    assert overview._clipboard_now() == {"on": False, "mark": None}


def test_only_a_device_with_full_access_may_ask():
    for method in ("GET", "PUT"):
        assert access.needed_level(method, "/api/linked/clipboard") == "full"
        assert access.may("all", method, "/api/linked/clipboard")
        assert not access.may("chat", method, "/api/linked/clipboard")
    # And none may turn it on.
    assert not any(access.may(level, "PUT", "/api/linked-devices") for level in ("watch", "chat", "full", "all"))


def test_only_a_device_that_may_use_it_hears_about_it(board, monkeypatch):
    def told(level):
        asked = []
        monkeypatch.setattr(overview, "follow_home", lambda *_a, clipboard: asked.append(clipboard) or iter(()))
        asyncio.run(routes.live(beat = 15, device = {**FULL, "level": level}))
        return asked

    assert told("full") == [True]
    assert told("chat") == [False]
    monkeypatch.setattr(clipboard, "_board", False)
    assert told("full") == [False]


def test_what_a_password_manager_copied_stays_here(board):
    board.clip = clipboard.Clip(None, private = True)
    assert routes.read_clipboard(FULL) == {"text": None, "private": True, "mark": 7}


def test_a_text_too_long_and_a_busy_clipboard_say_so(board):
    board.clip = clipboard.Clip("x" * (clipboard.MOST_LETTERS + 1))
    assert refused(lambda: routes.read_clipboard(FULL)) == (413, "too_long")
    board.busy = True
    assert refused(lambda: routes.read_clipboard(FULL)) == (503, "clipboard_busy")
    assert refused(lambda: routes.write_clipboard(routes.ClipboardText(text = "x"), FULL)) == (503, "clipboard_busy")


def test_the_live_line_tells_that_something_was_copied_and_never_what(board, monkeypatch):
    monkeypatch.setattr(overview, "_HOME_EVERY_SECONDS", 0.01)

    async def heard(wanted, **kwargs):
        lines, marks = overview.follow_home("device", 0.05, **kwargs), []
        async for raw in lines:
            assert b"copied here" not in raw and b"secret" not in raw
            told = json.loads(raw)
            if told["op"] == "clipboard":
                assert told["on"] is board.settings["clipboard"]
                marks.append(told["mark"])
                board.write("secret")
            if len(marks) == wanted or told["op"] == "alive":
                break
        await lines.aclose()
        return marks

    assert asyncio.run(heard(2, clipboard = True)) == [7, 8]
    assert asyncio.run(heard(1)) == []


class Other:
    """Another computer, without the line to it."""

    def __init__(self, status = 200, told = None):
        self.status, self.told, self.asked = status, told or {}, []

    async def call(self, method, target, *, headers = None, body = None, timeout = None):
        self.asked.append((method, target, json.loads(b"".join([piece async for piece in body])) if body else None))
        outer = self

        class Answer:
            status = outer.status

            async def json(self):
                return outer.told

        return Answer()


def share(monkeypatch, other, way):
    async def get(_id):
        return other

    monkeypatch.setattr(far_routes.line, "get", get)
    return asyncio.run(far_routes.share_clipboard("a" * 16, far_routes.ClipboardRequest(way = way), "owner"))


def test_another_computer_gets_it_and_gives_its_own(board, monkeypatch):
    # Whoever sits here decides; the switch is only for the devices.
    board.settings["clipboard"] = False
    other = Other(told = {"mark": 3})
    assert share(monkeypatch, other, "send").status_code == 204
    assert other.asked == [("PUT", "/api/linked/clipboard", {"text": "copied here"})]
    share(monkeypatch, Other(told = {"text": "copied there", "private": False}), "get")
    assert board.clip.text == "copied there"


@pytest.mark.parametrize("other, code", [
    (Other(403, {"detail": {"code": "clipboard_off", "message": "…"}}), "clipboard_off"),
    (Other(404, {"detail": "Not Found"}), "clipboard_old"),
    (Other(500, None), "failed"),
    (Other(200, {"text": None, "private": True}), "clipboard_private"),
    (Other(200, {"text": None, "private": False}), "clipboard_empty"),
])
def test_why_another_computer_gave_nothing(board, monkeypatch, other, code):
    assert refused(lambda: share(monkeypatch, other, "get"))[1] == code
    assert board.clip.text == "copied here"


def test_nothing_private_or_empty_is_sent(board, monkeypatch):
    other = Other()
    board.clip = clipboard.Clip(None, private = True)
    assert refused(lambda: share(monkeypatch, other, "send")) == (409, "clipboard_private")
    board.clip = clipboard.Clip(None)
    assert refused(lambda: share(monkeypatch, other, "send")) == (409, "clipboard_empty")
    assert other.asked == []


REAL = r"""
import ctypes, sys
from ctypes import wintypes as w
user = ctypes.WinDLL("user32", use_last_error = True)
user.CreateWindowStationW.restype = user.CreateDesktopW.restype = user.GetProcessWindowStation.restype = w.HANDLE
user.CreateWindowStationW.argtypes = [w.LPCWSTR, w.DWORD, w.DWORD, w.LPVOID]
user.SetProcessWindowStation.argtypes = user.SetThreadDesktop.argtypes = [w.HANDLE]
user.CreateDesktopW.argtypes = [w.LPCWSTR, w.LPCWSTR, w.LPVOID, w.DWORD, w.DWORD, w.LPVOID]
user.GetUserObjectInformationW.argtypes = [w.HANDLE, ctypes.c_int, w.LPVOID, w.DWORD, w.LPVOID]
station = user.CreateWindowStationW(None, 0, 0x37F, None)
if not station or not user.SetProcessWindowStation(station):
    sys.exit(77)
name = ctypes.create_unicode_buffer(200)
user.GetUserObjectInformationW(user.GetProcessWindowStation(), 2, name, 400, None)
if not name.value or name.value.lower() == "winsta0":
    sys.exit(77)
user.SetThreadDesktop(user.CreateDesktopW("t", None, None, 0, 0x10000000, None))

from core.linked_devices import clipboard as c
before = c.mark()
assert before == 0
text = "first line\nзвезда 🦇 \"quotes\"\n" + "x" * 50_000
c.write(text)
assert c.read() == c.Clip(text.replace("\n", "\r\n")), repr(c.read())[:80]
assert c.mark() != before
c.write("two"); assert c.read().text == "two"

board = c._get(); user = board._user
def mark_private(name, value):
    board._open(window)
    kind = user.RegisterClipboardFormatW(name)
    block = board._kernel.GlobalAlloc(2, 4)
    at = board._kernel.GlobalLock(block); ctypes.memmove(at, value, 4); board._kernel.GlobalUnlock(block)
    assert user.SetClipboardData(kind, block); user.CloseClipboard()
window = user.CreateWindowExW(0, "STATIC", None, 0, 0, 0, 0, 0, None, None, None, None)
for name, value, private in (
    ("CanIncludeInClipboardHistory", b"\1\0\0\0", False), ("CanIncludeInClipboardHistory", b"\0\0\0\0", True),
    ("CanUploadToCloudClipboard", b"\0\0\0\0", True),
    ("ExcludeClipboardContentFromMonitorProcessing", b"\0\0\0\0", True), ("Clipboard Viewer Ignore", b"\1\0\0\0", True),
):
    c.write("hunter2"); mark_private(name, value)
    assert c.read() == (c.Clip(private = True) if private else c.Clip("hunter2")), name
board._open(window); user.EmptyClipboard(); user.CloseClipboard()
assert c.read() == c.Clip()
# No text, no news.
c.write("three"); last = c.mark()
board._open(window); user.EmptyClipboard(); user.CloseClipboard()
assert c.mark() == last
# Somebody else has it open.
board._open(window)
try:
    c.write("no")
except c.Busy:
    pass
else:
    raise AssertionError
print("fine")
"""


@pytest.mark.skipif(sys.platform != "win32", reason = "Windows calls")
def test_the_real_windows_clipboard():
    done = subprocess.run(
        [sys.executable, "-X", "utf8", "-c", REAL], cwd = BACKEND, capture_output = True, text = True, encoding = "utf-8", timeout = 60,
    )
    if done.returncode == 77:
        pytest.skip("no window station of its own")
    assert done.stdout.strip() == "fine", done.stderr[-2000:]
