# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Devices linked to this computer. The row says who and how much; the key is sealed beside it."""

from __future__ import annotations

import base64
import os
import sqlite3
import threading
import time
from pathlib import Path
from typing import Optional

from storage import credential_secrets
from storage.studio_db import connect_studio_db
from utils.paths import ensure_dir, studio_db_path

KEY_KIND = "linked_device"
_SEEN_EVERY_SECONDS = 20.0

_schema_lock = threading.Lock()
_schema_ready: set[Path] = set()
_seen: dict[str, float] = {}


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
                CREATE TABLE IF NOT EXISTS linked_devices (
                    id TEXT PRIMARY KEY,
                    subject TEXT NOT NULL,
                    name TEXT NOT NULL,
                    model TEXT NOT NULL DEFAULT '',
                    platform TEXT NOT NULL DEFAULT '',
                    level TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    last_seen_at INTEGER,
                    last_route TEXT
                ) WITHOUT ROWID
                """
            )
            conn.commit()
            _schema_ready.add(key)
    return conn


def _device(row: sqlite3.Row) -> dict:
    return {
        "id": row["id"],
        "subject": row["subject"],
        "name": row["name"],
        "model": row["model"],
        "platform": row["platform"],
        "level": row["level"],
        "createdAt": row["created_at"],
        "lastSeenAt": row["last_seen_at"],
        "lastRoute": row["last_route"],
    }


def _now() -> int:
    return int(time.time() * 1000)


def add(*, subject: str, name: str, model: str, platform: str, level: str, key: bytes) -> dict:
    device_id = os.urandom(8).hex()
    credential_secrets.upsert_secret(
        KEY_KIND, device_id, base64.b64encode(key).decode("ascii")
    )
    conn = _connect()
    try:
        conn.execute(
            "INSERT INTO linked_devices (id, subject, name, model, platform, level, created_at) "
            "VALUES (?, ?, ?, ?, ?, ?, ?)",
            (device_id, subject, name, model, platform, level, _now()),
        )
        conn.commit()
    finally:
        conn.close()
    device = get(device_id)
    assert device is not None
    return device


def get(device_id: str) -> Optional[dict]:
    conn = _connect()
    try:
        row = conn.execute("SELECT * FROM linked_devices WHERE id = ?", (device_id,)).fetchone()
        return _device(row) if row is not None else None
    finally:
        conn.close()


def key_of(device_id: str) -> Optional[bytes]:
    sealed = credential_secrets.get_secret(KEY_KIND, device_id)
    return base64.b64decode(sealed) if sealed else None


def list_all() -> list[dict]:
    conn = _connect()
    try:
        rows = conn.execute("SELECT * FROM linked_devices ORDER BY created_at").fetchall()
        return [_device(row) for row in rows]
    finally:
        conn.close()


def update(device_id: str, *, name: Optional[str] = None, level: Optional[str] = None) -> bool:
    conn = _connect()
    try:
        done = conn.execute(
            "UPDATE linked_devices SET name = COALESCE(?, name), level = COALESCE(?, level) "
            "WHERE id = ?",
            (name, level, device_id),
        )
        conn.commit()
        return done.rowcount > 0
    finally:
        conn.close()


def remove(device_id: str) -> bool:
    """The key goes first: from here on nothing the device sends can be opened."""
    credential_secrets.delete_secret(KEY_KIND, device_id)
    conn = _connect()
    try:
        done = conn.execute("DELETE FROM linked_devices WHERE id = ?", (device_id,))
        conn.commit()
        return done.rowcount > 0
    finally:
        conn.close()


def seen(device_id: str, route: str) -> None:
    """Note that the device is here, at most every few seconds."""
    now = time.monotonic()
    if now - _seen.get(device_id, -_SEEN_EVERY_SECONDS) < _SEEN_EVERY_SECONDS:
        return
    _seen[device_id] = now
    conn = _connect()
    try:
        conn.execute(
            "UPDATE linked_devices SET last_seen_at = ?, last_route = ? WHERE id = ?",
            (_now(), route, device_id),
        )
        conn.commit()
    finally:
        conn.close()


def reset_for_tests() -> None:
    with _schema_lock:
        _schema_ready.clear()
    _seen.clear()
