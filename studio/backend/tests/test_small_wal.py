# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The -wal file stays small. On Windows the virus scanner reads all of it at every open after a change, so at
SQLite's usual 4 MB each request waited a quarter of a second or more while an answer was being written."""

from __future__ import annotations

import pytest

from storage import sqlite_gate, studio_db


@pytest.fixture(autouse = True)
def _fresh(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    studio_db.reset_schema_state_for_tests()
    yield
    studio_db.reset_schema_state_for_tests()


def test_many_writes_leave_a_small_log():
    log = studio_db.studio_db_path().with_name(studio_db.studio_db_path().name + "-wal")
    # Something always has the file open, as the running server does; otherwise SQLite removes the log by itself.
    keeper = studio_db.get_connection()
    try:
        keeper.execute("SELECT 1 FROM sqlite_master").fetchone()
        largest = 0
        for number in range(300):
            conn = studio_db.get_connection()
            conn.execute(
                "INSERT INTO app_settings (key, value_json, updated_at) VALUES (?, ?, '')", (f"k{number}", "x" * 9000)
            )
            conn.commit()
            conn.close()
            largest = max(largest, log.stat().st_size)
        # A little above the limit is fine: the log is only cut when it starts over.
        assert 0 < largest < 3 * sqlite_gate._WAL_BYTES
        assert log.stat().st_size <= 2 * sqlite_gate._WAL_BYTES
        assert keeper.execute("SELECT count(*) FROM app_settings WHERE key LIKE 'k%'").fetchone()[0] == 300
    finally:
        keeper.close()


def test_every_connection_is_set_up_also_the_later_ones():
    for _ in range(3):
        conn = studio_db.get_connection()
        assert conn.execute("PRAGMA wal_autocheckpoint").fetchone()[0] == sqlite_gate._WAL_PAGES
        assert conn.execute("PRAGMA journal_size_limit").fetchone()[0] == sqlite_gate._WAL_BYTES
        assert conn.execute("PRAGMA synchronous").fetchone()[0] == 1
        conn.close()
