# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The other computers this one can use. The row says where, the key is sealed beside it."""

from __future__ import annotations

import base64
import json
import sqlite3
import threading
import time
from pathlib import Path
from typing import Optional

from storage import credential_secrets
from storage.studio_db import connect_studio_db
from utils.paths import ensure_dir, studio_db_path

KEY_KIND = "computer"

_schema_lock = threading.Lock()
_schema_ready: set[Path] = set()


def _connect() -> sqlite3.Connection:
    path = studio_db_path()
    ensure_dir(path.parent)
    conn = connect_studio_db(path, timeout = 5.0)
    conn.row_factory = sqlite3.Row
    key = path.resolve()
    with _schema_lock:
        if key not in _schema_ready:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS computers (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    platform TEXT NOT NULL DEFAULT '',
                    addresses TEXT NOT NULL DEFAULT '[]',
                    ssh TEXT,
                    created_at INTEGER NOT NULL,
                    last_seen_at INTEGER
                ) WITHOUT ROWID
                """
            )
            conn.commit()
            _schema_ready.add(key)
    return conn


def _computer(row: sqlite3.Row) -> dict:
    return {
        "id": row["id"],
        "name": row["name"],
        "platform": row["platform"],
        "addresses": json.loads(row["addresses"]),
        "ssh": json.loads(row["ssh"]) if row["ssh"] else None,
        "createdAt": row["created_at"],
        "lastSeenAt": row["last_seen_at"],
    }


def _now() -> int:
    return int(time.time() * 1000)


def add(
    *, device_id: str, key: bytes, name: str, platform: str = "", addresses: Optional[list[str]] = None,
    ssh: Optional[dict] = None,
) -> dict:
    """*device_id* is what the other computer calls this one, so no two computers share it."""
    credential_secrets.upsert_secret(KEY_KIND, device_id, base64.b64encode(key).decode("ascii"))
    conn = _connect()
    try:
        conn.execute(
            "INSERT OR REPLACE INTO computers (id, name, platform, addresses, ssh, created_at, last_seen_at) "
            "VALUES (?, ?, ?, ?, ?, ?, ?)",
            (
                device_id, name, platform, json.dumps(addresses or []),
                json.dumps(ssh) if ssh else None, _now(), _now(),
            ),
        )
        conn.commit()
    finally:
        conn.close()
    made = get(device_id)
    assert made is not None
    return made


def get(device_id: str) -> Optional[dict]:
    conn = _connect()
    try:
        row = conn.execute("SELECT * FROM computers WHERE id = ?", (device_id,)).fetchone()
        return _computer(row) if row is not None else None
    finally:
        conn.close()


def key_of(device_id: str) -> Optional[bytes]:
    sealed = credential_secrets.get_secret(KEY_KIND, device_id)
    return base64.b64decode(sealed) if sealed else None


def list_all() -> list[dict]:
    conn = _connect()
    try:
        return [_computer(row) for row in conn.execute("SELECT * FROM computers ORDER BY created_at")]
    finally:
        conn.close()


def update(
    device_id: str, *, name: Optional[str] = None, addresses: Optional[list[str]] = None,
    ssh: Optional[dict] = None, seen: bool = False,
) -> bool:
    conn = _connect()
    try:
        done = conn.execute(
            "UPDATE computers SET name = COALESCE(?, name), addresses = COALESCE(?, addresses), "
            "ssh = COALESCE(?, ssh), last_seen_at = COALESCE(?, last_seen_at) WHERE id = ?",
            (
                name, json.dumps(addresses) if addresses else None, json.dumps(ssh) if ssh else None,
                _now() if seen else None, device_id,
            ),
        )
        conn.commit()
        return done.rowcount > 0
    finally:
        conn.close()


def remove(device_id: str) -> bool:
    credential_secrets.delete_secret(KEY_KIND, device_id)
    conn = _connect()
    try:
        done = conn.execute("DELETE FROM computers WHERE id = ?", (device_id,))
        conn.commit()
        return done.rowcount > 0
    finally:
        conn.close()


def reset_for_tests() -> None:
    with _schema_lock:
        _schema_ready.clear()
