# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A phone sees the picture models by name, and can start only one of those."""

from __future__ import annotations

import asyncio

import pytest
from fastapi import HTTPException

from core.inference import chat_image_models, media_auto_switch, media_switch_backends
from core.inference.chat_image_models import ChatImageModel
from core.inference.media_model_index import MediaModelPick
from core.linked_devices import access, images
from routes import linked_devices as routes

FOLDER = r"C:\Users\someone\models\My painter"
HUB = ChatImageModel("maker/Painter-GGUF", MediaModelPick("maker/Painter-GGUF", "maker/Painter-GGUF", "painter-Q4_K_M.gguf", "gguf"), "maker/Painter-GGUF")
OWN = ChatImageModel(FOLDER, MediaModelPick(FOLDER, FOLDER, None, "pipeline"))


@pytest.fixture
def two_models(monkeypatch):
    class Backend:
        def status(self):
            return {"loaded": True, "repo_id": FOLDER, "model_kind": "pipeline"}

    monkeypatch.setattr(chat_image_models, "chat_image_models", lambda: [HUB, OWN])
    monkeypatch.setattr(media_switch_backends, "backend_for", lambda _owner: Backend())


def test_a_phone_reads_names_and_no_path(two_models):
    hub, own = images.listed()
    assert (hub["name"], hub["quant"], hub["loaded"]) == ("maker/Painter-GGUF", "Q4_K_M", False)
    assert own["name"] == "My painter" and own["loaded"] is True and "quant" not in own
    assert "someone" not in str([hub, own])


def test_it_starts_the_one_it_was_shown_and_nothing_else(two_models, monkeypatch):
    begun = []

    async def begin(_owner, pick, subject):
        begun.append((pick, subject))

    monkeypatch.setattr(media_auto_switch, "_start_load", begin)
    monkeypatch.setattr(routes, "_me", lambda _device: {"name": "x"})
    mark = images.listed()[1]["id"]
    asyncio.run(routes.start_image_model(mark, {"id": "d"}, "owner"))
    assert begun == [(OWN.pick, "owner")]
    for other in ("maker/Painter-GGUF", FOLDER, "0" * 20):
        with pytest.raises(HTTPException) as refused:
            asyncio.run(routes.start_image_model(other, {"id": "d"}, "owner"))
        assert refused.value.status_code == 404
    assert len(begun) == 1


def test_who_may_start_one():
    start = "/api/linked/image-models/0123456789abcdef0123/start"
    assert access.needed_level("GET", "/api/linked/image-models") == access.WATCH
    assert access.needed_level("POST", start) == access.FULL
    assert access.needed_level("POST", "/api/linked/image-models/stop") == access.FULL
    # The computer's own way to load one takes a path or any name from the hub.
    assert access.needed_level("POST", "/api/inference/images/load") is None
