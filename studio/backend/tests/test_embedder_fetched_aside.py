# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""An answer never waits for the search model to be downloaded."""

from __future__ import annotations

import threading
import time

import pytest

from core.rag import conversation_archive, embeddings
from core.rag.embed_llama_server import LlamaServerBackend


@pytest.fixture
def nothing_on_disk(monkeypatch):
    """No model on the disk, and a download that takes as long as the test likes."""
    asked, arrive, begun = [], threading.Event(), threading.Event()

    def fetch(self, desired, _candidates):
        asked.append((desired, threading.current_thread().name))
        begun.set()
        arrive.wait(5)
        return "model.gguf"

    monkeypatch.setattr(LlamaServerBackend, "_planned_family_path", staticmethod(lambda *_: None))
    monkeypatch.setattr(LlamaServerBackend, "_resolve_cached_gguf", staticmethod(lambda *_a, **_k: None))
    monkeypatch.setattr(LlamaServerBackend, "_resolve_uncached_model_path", fetch)
    monkeypatch.setattr(LlamaServerBackend, "_fetching", {})
    yield asked, arrive, begun
    arrive.set()


def test_an_answer_does_not_wait_and_the_model_is_fetched_once(nothing_on_disk):
    asked, arrive, begun = nothing_on_disk
    backend = LlamaServerBackend()
    began = time.monotonic()
    for _ in range(3):
        with embeddings.from_disk_only(), pytest.raises(embeddings.EmbeddingModelDownloadRequiredError):
            backend._resolve_model_path("some/model")
    assert time.monotonic() - began < 2
    assert begun.wait(5)
    assert [name for _, name in asked] == ["embedder-fetch"]


def test_indexing_documents_still_waits_for_it(nothing_on_disk):
    asked, arrive, _ = nothing_on_disk
    arrive.set()
    assert LlamaServerBackend()._resolve_model_path("some/model") == "model.gguf"
    assert asked[0][1] == threading.current_thread().name


@pytest.mark.parametrize("name", ["archive_turns", "reachable", "recall", "_prewarm_batch"])
def test_everything_an_answer_waits_on_is_marked(name, monkeypatch):
    assert hasattr(getattr(conversation_archive, name), "__wrapped__")
    assert not embeddings.disk_only()
