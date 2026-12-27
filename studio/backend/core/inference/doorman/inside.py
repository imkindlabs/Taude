# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Lets this computer visit a website that a command serves inside the Windows folder lock.

The lock keeps a command away from every program on this computer, and Windows can only take that away
in both directions at once: a website started inside could be opened by nobody. So the command is started
by this small program, inside the same lock. It holds a private pipe to Bleep, and for each visitor Bleep
names a port and this program connects to it. Nothing inside can ask for anything through it: a visit only
ever begins outside.

Run as a script it is the inside; ../site_doors.py is the outside. Standard library only, and as little
of it as possible: this stays in memory for as long as the command runs.
"""

import _thread
import _winapi
import os
import socket
import sys

SETTINGS = "BLEEP_DOORMAN"
CHUNK = 64 * 1024
_OVERLAPPED = 0x40000000


class Pipe:
    """A named pipe that can be read and written at the same time, and closed while somebody waits on it."""

    def __init__(self, handle):
        self._handle = handle
        self._lock = _thread.allocate_lock()
        self._waiting = []

    @classmethod
    def open(cls, name):
        return cls(
            _winapi.CreateFile(
                name,
                _winapi.GENERIC_READ | _winapi.GENERIC_WRITE,
                0,
                _winapi.NULL,
                _winapi.OPEN_EXISTING,
                _OVERLAPPED,
                _winapi.NULL,
            )
        )

    def _finish(self, begin):
        with self._lock:
            if self._handle is None:
                raise OSError("the pipe is closed")
            asked, _ = begin(self._handle)
            self._waiting.append(asked)
        try:
            count, error = asked.GetOverlappedResult(True)
        finally:
            with self._lock:
                self._waiting.remove(asked)
        if error:
            raise OSError(error, "the pipe ended")
        return asked, count

    def recv(self, size):
        try:
            asked, _ = self._finish(lambda h: _winapi.ReadFile(h, size, overlapped = True))
        except BrokenPipeError:
            return b""
        return bytes(asked.getbuffer())

    def sendall(self, data):
        view = memoryview(data)
        while view:
            _, count = self._finish(lambda h: _winapi.WriteFile(h, view, overlapped = True))
            view = view[count:]

    def accept(self):
        self._finish(lambda h: (_winapi.ConnectNamedPipe(h, overlapped = True), 0))

    def other_end(self):
        """The process on the inside."""
        import ctypes

        pid = ctypes.c_ulong()
        with self._lock:
            if self._handle is None or not ctypes.windll.kernel32.GetNamedPipeClientProcessId(
                ctypes.c_void_p(self._handle), ctypes.byref(pid)
            ):
                raise OSError("the pipe is closed")
        return pid.value

    def close(self):
        with self._lock:
            handle, self._handle = self._handle, None
            for asked in self._waiting:
                asked.cancel()
        if handle is not None:
            _winapi.CloseHandle(handle)


def exactly(side, size):
    got = b""
    while len(got) < size:
        more = side.recv(size - len(got))
        if not more:
            raise OSError("ended early")
        got += more
    return got


def carry(one, other):
    """Everything from one side to the other, both ways, until either side is done."""
    done = _thread.allocate_lock()
    done.acquire()

    def pump(source, target, last):
        try:
            while data := source.recv(CHUNK):
                target.sendall(data)
        except OSError:
            pass
        for side in (source, target):
            shut(side)
        if last:
            done.release()

    _thread.start_new_thread(pump, (one, other, True))
    pump(other, one, False)
    done.acquire()


def shut(side):
    try:
        if isinstance(side, socket.socket):
            # Wakes a thread that waits on it, which closing alone does not.
            side.shutdown(socket.SHUT_RDWR)
    except OSError:
        pass
    try:
        side.close()
    except OSError:
        pass


def knock(port):
    """The website itself, on whichever of the two own addresses it listens."""
    for family, host in ((socket.AF_INET, "127.0.0.1"), (socket.AF_INET6, "::1")):
        sock = socket.socket(family, socket.SOCK_STREAM)
        try:
            sock.settimeout(3)
            sock.connect((host, port))
            sock.settimeout(None)
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            return sock
        except OSError:
            sock.close()
    return None


def wait_at_the_door(name, word):
    """One waiting line for the next visitor. As soon as one is taken, another begins to wait."""
    try:
        pipe = Pipe.open(name)
        pipe.sendall(word)
        port = int.from_bytes(exactly(pipe, 2), "big")
    except OSError:
        return  # Bleep closed the door
    _thread.start_new_thread(wait_at_the_door, (name, word))
    site = knock(port)
    try:
        pipe.sendall(b"y" if site else b"n")
    except OSError:
        site = shut(site) if site else None
    if site:
        carry(pipe, site)
    else:
        shut(pipe)


def main():
    name, word, command = os.environ.pop(SETTINGS).split("\n", 2)
    _thread.start_new_thread(wait_at_the_door, (name, word.encode()))
    # The same line the lock would have started, with the same three streams.
    streams = [_winapi.GetStdHandle(which) for which in (-10, -11, -12)]
    for stream in streams:
        if stream:
            os.set_handle_inheritable(stream, True)

    class Start:
        dwFlags = 0x100  # STARTF_USESTDHANDLES
        wShowWindow = 0
        hStdInput, hStdOutput, hStdError = (stream or 0 for stream in streams)
        lpAttributeList = None

    process, thread, _, _ = _winapi.CreateProcess(None, command, None, None, True, 0, None, None, Start)
    _winapi.CloseHandle(thread)
    _winapi.WaitForSingleObject(process, _winapi.INFINITE)
    _winapi.TerminateProcess(_winapi.GetCurrentProcess(), _winapi.GetExitCodeProcess(process))


if __name__ == "__main__":
    main()
