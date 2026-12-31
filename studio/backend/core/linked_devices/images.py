# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The picture models a phone can start. It names one by a short mark, so no path of this computer
goes out and nothing that is not in this list can be asked for."""

from __future__ import annotations

import hashlib
from pathlib import PurePosixPath, PureWindowsPath
from typing import TYPE_CHECKING, Optional

if TYPE_CHECKING:
    from core.inference.chat_image_models import ChatImageModel
    from core.inference.media_model_index import MediaModelPick


def _mark(model: ChatImageModel) -> str:
    whole = f"{model.pick.model_path}\0{model.pick.gguf_filename or ''}"
    return hashlib.sha256(whole.encode()).hexdigest()[:20]


def _title(name: str) -> str:
    """A model from the hub keeps its maker, one from a folder shows only the folder's own name."""
    if PureWindowsPath(name).is_absolute() or PurePosixPath(name).is_absolute():
        return PureWindowsPath(name).name or name
    return name


def listed() -> list[dict]:
    from core.inference.chat_image_models import chat_image_models
    from core.inference.media_model_index import resident_is_pick
    from core.inference.media_switch_backends import backend_for
    from core.inference.gpu_arbiter import DIFFUSION
    from hub.utils.gguf import extract_quant_token

    status = backend_for(DIFFUSION).status() or {}
    out = []
    for model in chat_image_models():
        quant = extract_quant_token(model.pick.gguf_filename) if model.pick.gguf_filename else None
        entry = {
            "id": _mark(model),
            "name": _title(model.name),
            "loaded": resident_is_pick(status, model.pick.model_id, model.pick),
        }
        out.append({**entry, "quant": quant} if quant else entry)
    return out


def find(mark: str) -> Optional[MediaModelPick]:
    from core.inference.chat_image_models import chat_image_models

    return next((model.pick for model in chat_image_models() if _mark(model) == mark), None)


async def start(pick: MediaModelPick, subject: str) -> None:
    """Begin to load it. It only takes what lies on this computer already."""
    from core.inference.gpu_arbiter import DIFFUSION
    from core.inference.media_auto_switch import _start_load

    await _start_load(DIFFUSION, pick, subject)
