# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""How the computer is doing, for the phone's Computer page: memory, graphics card, disk and speed."""

from __future__ import annotations

import shutil
import threading
import time
from typing import Any, Optional

# Several phones that look at once cost one reading.
_KEEP_SECONDS = 2.0
_lock = threading.Lock()
_last: tuple[float, dict] = (0.0, {})
_GIB = 1024**3


def _graphics() -> list[dict]:
    from utils.hardware.hardware import get_visible_gpu_utilization

    # Without a context: a look from the sofa must not take memory on the card.
    found = get_visible_gpu_utilization(no_context = True).get("devices") or []
    cards = []
    for card in found:
        total = card.get("vram_total_gb")
        if not total:
            continue
        cards.append(
            {
                "name": card.get("name") or "Graphics card",
                "used": card.get("vram_used_gb"),
                "total": total,
                "busy": card.get("gpu_utilization_pct"),
                "heat": card.get("temperature_c"),
            }
        )
    # Without PyTorch the app counts itself as "no graphics card", while the chat model still runs on one.
    return [{k: v for k, v in card.items() if v is not None} for card in cards or _nvidia()]


def _nvidia() -> list[dict]:
    from utils.hardware import gpu_query, nvidia

    if not nvidia.has_nvidia_driver():
        return []
    fields = "name,memory.used,memory.total,utilization.gpu,temperature.gpu"
    said = gpu_query.run_nvidia_smi(
        [nvidia._nvidia_smi_executable(), f"--query-gpu={fields}", "--format=csv,noheader,nounits"],
        capture_output = True,
        text = True,
        encoding = "utf-8",
        errors = "replace",
        timeout = 5,
        env = nvidia.child_env_without_native_path_secret(),
        **nvidia._windows_hidden_subprocess_kwargs(),
    )
    cards = []
    for line in said.stdout.splitlines() if said.returncode == 0 else ():
        name, *numbers = (cell.strip() for cell in line.split(","))
        used, total, busy, heat = (nvidia._parse_smi_value(cell) for cell in (*numbers, "", "", "", "")[:4])
        if total:
            cards.append(
                {
                    "name": name,
                    "used": None if used is None else round(used / 1024, 1),
                    "total": round(total / 1024, 1),
                    "busy": busy,
                    "heat": heat,
                }
            )
    return cards


def _app_memory() -> Optional[float]:
    """What Bleep's own server takes, without the model."""
    import psutil

    try:
        return round(psutil.Process().memory_info().rss / _GIB, 2)
    except psutil.Error:
        return None


def _read() -> dict:
    import psutil

    from utils.paths.storage_roots import hf_default_cache_dir

    memory = psutil.virtual_memory()
    out: dict[str, Any] = {
        "memory": {
            "used": round((memory.total - memory.available) / _GIB, 1),
            "total": round(memory.total / _GIB, 1),
        },
        "app": _app_memory(),
        "busy": psutil.cpu_percent(interval = None),
    }
    try:
        out["cards"] = _graphics()
    except Exception:  # noqa: BLE001 - a card that can't be read is simply not shown
        out["cards"] = []
    try:
        place = hf_default_cache_dir()
        while not place.exists() and place != place.parent:
            place = place.parent
        disk = shutil.disk_usage(place)
        out["disk"] = {"free": round(disk.free / _GIB, 1), "total": round(disk.total / _GIB, 1)}
    except OSError:
        pass
    return {key: value for key, value in out.items() if value is not None}


def reading() -> dict:
    global _last
    with _lock:
        at, kept = _last
        if not kept or time.monotonic() - at > _KEEP_SECONDS:
            kept = _read()
            _last = (time.monotonic(), kept)
        return kept
