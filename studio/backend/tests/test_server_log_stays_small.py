# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The log of a server that runs for weeks keeps its start and its newest lines, and stays small."""

from __future__ import annotations

import os

import pytest

import run as run_mod


@pytest.fixture
def small(monkeypatch):
    monkeypatch.setattr(run_mod, "_LOG_MAX_BYTES", 20_000)
    monkeypatch.setattr(run_mod, "_LOG_KEEP_FIRST_BYTES", 1_000)
    monkeypatch.setattr(run_mod, "_LOG_KEEP_LAST_BYTES", 5_000)


def _open(path):
    fd = os.open(str(path), os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    return os.fdopen(fd, "w", encoding = "utf-8", errors = "replace", buffering = 1)


def test_the_middle_goes_and_every_line_left_is_whole(tmp_path, small):
    path = tmp_path / "server.log"
    fh = _open(path)
    writer = run_mod._AsyncLogFile(fh, path = path)
    for n in range(4000):
        writer.write(f"line {n} é\n")
        if n % 100 == 0:
            writer.drain()
    assert writer.close()
    fh.close()
    assert path.stat().st_size <= 22_000
    lines = path.read_text(encoding = "utf-8").splitlines()
    assert lines[0] == "line 0 é" and lines[-1] == "line 3999 é"
    dropped = [n for n, line in enumerate(lines) if line.startswith("[older lines")]
    assert dropped
    numbers = [int(line.split()[1]) for line in lines if not line.startswith("[")]
    assert numbers == sorted(set(numbers)) and "" not in lines


def test_a_short_log_and_a_console_are_left_alone(tmp_path, small):
    path = tmp_path / "server.log"
    fh = _open(path)
    writer = run_mod._AsyncLogFile(fh, path = path)
    writer.write("hello\n" * 100)
    assert writer.close()
    assert path.read_text().splitlines() == ["hello"] * 100
    fh.close()

    said = []

    class Console:
        def write(self, text):
            said.append(text)

        def flush(self):
            pass

    console = run_mod._AsyncLogFile(Console())
    console.write("x" * 50_000)
    assert console.close() and "".join(said) == "x" * 50_000
