# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Fish Audio's own request format, its voices and what a person is told when it says no."""

import asyncio
import io
import json
import wave

import httpx
import pytest
from fastapi import HTTPException

from core.inference import external_provider, fish_audio
from core.inference.external_provider import ExternalProviderClient
from core.inference.providers import get_connectable_provider_info, only_speaks

PCM = b"\x01\x00\x02\x00" * 50


@pytest.fixture
def fish(monkeypatch):
    """Answers like api.fish.audio; what was asked lands in ``asked``."""
    asked: list[httpx.Request] = []
    library = [
        {"_id": "a" * 32, "type": "tts", "title": "  Sarah\n"},
        {"_id": "b" * 32, "type": "tts", "title": "Mine"},
        {"_id": "c" * 32, "type": "svc", "title": "A song voice"},
        {"_id": "", "title": "No id"},
    ]

    def answer(request: httpx.Request) -> httpx.Response:
        asked.append(request)
        if request.headers["authorization"] != "Bearer key":
            return httpx.Response(401, json = {"status": 401, "message": "Invalid Token"})
        if request.url.path == "/model":
            own = request.url.params.get("self") == "true"
            return httpx.Response(200, json = {"items": library[1:2] if own else library})
        body = json.loads(request.content)
        if request.headers["model"] == "s3-pro":
            return httpx.Response(402, json = {"message": "Insufficient Balance"})
        if body.get("reference_id") == "gone":
            return httpx.Response(400, json = {"message": "Reference not found", "status": 400})
        return httpx.Response(200, content = PCM, headers = {"content-type": "audio/pcm"})

    monkeypatch.setattr(
        external_provider, "_http_client", httpx.AsyncClient(transport = httpx.MockTransport(answer))
    )
    return asked


def _client(key = "key", kind = "fish_audio", base = "https://api.fish.audio"):
    return ExternalProviderClient(kind, base, key)


@pytest.mark.parametrize(
    "kind, base",
    [("fish_audio", "https://api.fish.audio"), ("custom", "https://api.fish.audio/v1")],
)
def test_text_is_sent_the_way_fish_audio_wants_it(fish, kind, base):
    sound, media = asyncio.run(
        _client(kind = kind, base = base).create_speech("Hello", "s3-pro-free", "a" * 32, speed = 1.5)
    )
    (request,) = fish
    assert str(request.url) == "https://api.fish.audio/v1/tts"
    assert request.headers["model"] == "s3-pro-free"
    # No speed: the free models refuse every other one.
    assert json.loads(request.content) == {
        "text": "Hello",
        "format": "pcm",
        "sample_rate": 44100,
        "reference_id": "a" * 32,
    }
    assert media == "audio/wav"
    with wave.open(io.BytesIO(sound)) as played:
        assert played.getframerate() == 44100
        assert played.readframes(1000) == PCM


def test_speed_instructions_and_the_usual_voice(fish):
    asyncio.run(
        _client().create_speech(
            "Hello", "s2.1-pro", "alloy", "mp3", speed = 3, instructions = " whispering "
        )
    )
    assert json.loads(fish[0].content) == {
        "text": "[whispering] Hello",
        "format": "mp3",
        "prosody": {"speed": 2.0},
    }


def test_own_voices_come_first_and_the_language_is_asked_for(fish):
    voices = asyncio.run(_client().list_voices("s3-pro-free", language = "pt-BR"))
    assert voices == [{"id": "b" * 32, "name": "Mine"}, {"id": "a" * 32, "name": "Sarah"}]
    assert fish[1].url.params["language"] == "pt"
    assert asyncio.run(_client(key = "wrong").list_voices()) == []


def test_the_model_list_shows_whether_the_key_works(fish):
    models = [model["id"] for model in asyncio.run(_client().list_models())]
    assert models[0] == "s3-pro-free"
    assert models == get_connectable_provider_info("fish_audio")["default_models"]
    with pytest.raises(httpx.HTTPStatusError):
        asyncio.run(_client(key = "wrong").list_models())


@pytest.mark.parametrize(
    "key, model, voice, told",
    [
        ("wrong", "s3-pro-free", "alloy", "didn't accept the API key"),
        ("key", "s3-pro", "alloy", "s3-pro-free costs nothing"),
        ("key", "s3-pro-free", "gone", "doesn't know this voice"),
    ],
)
def test_a_refusal_says_what_to_do(fish, monkeypatch, key, model, voice, told):
    from starlette.requests import Request

    from models.inference import AudioSpeechRequest
    from routes import inference

    row = {
        "provider_type": "fish_audio",
        "base_url": "",
        "is_enabled": True,
        "display_name": "Fish Audio",
    }
    monkeypatch.setattr(inference.providers_db, "get_provider", lambda _id: row)
    monkeypatch.setattr(inference, "validate_provider_base_url", lambda url: url)
    monkeypatch.setattr(inference, "resolve_provider_api_key_or_400", lambda *a, **k: key)
    monkeypatch.setattr(inference, "_saved_extra_headers_kwarg", lambda *a: {})

    async def wait():
        await asyncio.sleep(3600)

    request = Request({"type": "http", "method": "POST", "headers": [], "path": "/", "query_string": b""}, wait)
    body = AudioSpeechRequest(input = "Hi", model = model, voice = voice, provider_id = "one")
    with pytest.raises(HTTPException) as refused:
        asyncio.run(inference._external_tts_speech(body, request))
    assert refused.value.status_code == 502
    assert told in refused.value.detail


def test_it_only_speaks():
    assert only_speaks("fish_audio")
    assert not only_speaks("openai") and not only_speaks(None)
    assert not fish_audio.is_fish_audio("custom", "https://fish.audio.example/v1")
