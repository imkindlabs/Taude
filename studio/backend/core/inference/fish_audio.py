# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Fish Audio's speech API, which has its own request format (docs.fish.audio)."""

import io
import json
import wave
from typing import Any, Optional
from urllib.parse import urlsplit

import httpx

HOST = "api.fish.audio"
# The model goes in a header, and Fish Audio bills a name it doesn't know as s3-pro.
MODELS = ("s3-pro-free", "s3-pro", "s2.1-pro-free", "s2.1-pro", "drama-3", "s2-pro")
_PAGE = 50
_RATE = 44_100


def is_fish_audio(provider_type: Optional[str], base_url: Optional[str]) -> bool:
    """The Fish Audio connection, or a custom one pointed at Fish Audio's own API."""
    if provider_type != "custom":
        return provider_type == "fish_audio"
    try:
        return (urlsplit(base_url or "").hostname or "").lower() == HOST
    except ValueError:
        return False


def _url(base_url: str, path: str) -> str:
    return base_url.rstrip("/").removesuffix("/v1") + path


async def speak(
    client: httpx.AsyncClient,
    base_url: str,
    headers: dict[str, str],
    timeout: Any,
    *,
    text: str,
    model: str,
    voice: Optional[str] = None,
    response_format: str = "wav",
    speed: Optional[float] = None,
    instructions: Optional[str] = None,
) -> tuple[bytes, str]:
    body: dict[str, Any] = {
        "text": f"[{instructions.strip()}] {text}" if instructions and instructions.strip() else text,
        "format": response_format,
    }
    # Sound that is sent as it is made can't say its own length, so its header is written here.
    plain = response_format == "wav"
    if plain:
        body |= {"format": "pcm", "sample_rate": _RATE}
    # "alloy" is what Studio asks for where nobody chose a voice; Fish Audio then uses its own.
    if voice and voice != "alloy":
        body["reference_id"] = voice
    # The free models refuse any other speed.
    if speed is not None and speed != 1 and not model.endswith("-free"):
        body["prosody"] = {"speed": min(2.0, max(0.5, speed))}
    response = await client.post(
        _url(base_url, "/v1/tts"), headers = {**headers, "model": model}, json = body, timeout = timeout
    )
    response.raise_for_status()
    if plain:
        if not response.content or len(response.content) % 2:
            raise httpx.DecodingError("Fish Audio sent no sound.")
        made = io.BytesIO()
        with wave.open(made, "wb") as writer:
            writer.setnchannels(1)
            writer.setsampwidth(2)
            writer.setframerate(_RATE)
            writer.writeframes(response.content)
        return made.getvalue(), "audio/wav"
    media_type = (response.headers.get("content-type") or "").split(";")[0].strip()
    return response.content, media_type or f"audio/{response_format}"


async def list_models(
    client: httpx.AsyncClient, base_url: str, headers: dict[str, str], timeout: Any
) -> list[dict[str, Any]]:
    """Fish Audio has no list of its models; asking for its voices shows whether the key works."""
    response = await client.get(
        _url(base_url, "/model"),
        params = {"page_size": 1, "self": "true"},
        headers = headers,
        timeout = timeout,
    )
    response.raise_for_status()
    return [{"id": model, "object": "model", "owned_by": "fish-audio"} for model in MODELS]


async def list_voices(
    client: httpx.AsyncClient,
    base_url: str,
    headers: dict[str, str],
    timeout: Any,
    language: Optional[str] = None,
) -> list[dict[str, str]]:
    """The account's own voices, then the best liked ones of the Voice Library in ``language``."""
    spoken = (language or "en").split("-")[0].lower()
    voices: dict[str, dict[str, str]] = {}
    for which in ({"self": "true"}, {"language": spoken, "sort_by": "score"}):
        response = await client.get(
            _url(base_url, "/model"),
            params = {"page_size": _PAGE, **which},
            headers = headers,
            timeout = timeout,
        )
        response.raise_for_status()
        data = response.json()
        items = data.get("items") if isinstance(data, dict) else None
        for item in items if isinstance(items, list) else []:
            voice_id = item.get("_id") if isinstance(item, dict) else None
            if not isinstance(voice_id, str) or not voice_id or item.get("type", "tts") != "tts":
                continue
            title = item.get("title")
            name = " ".join(title.split())[:80] if isinstance(title, str) else ""
            voices.setdefault(voice_id, {"id": voice_id, "name": name or voice_id})
    return list(voices.values())


def problem(response: httpx.Response) -> str:
    """What went wrong, and what to do about it."""
    said = ""
    try:
        data = json.loads(response.text)
        if isinstance(data, dict) and isinstance(data.get("message"), str):
            said = data["message"].strip()[:200]
    except ValueError:
        pass
    if response.status_code == 401:
        return "Fish Audio didn't accept the API key. Check it under Settings > Model providers."
    if response.status_code == 402:
        return (
            "This Fish Audio model needs credit on your Fish Audio account. "
            "The model s3-pro-free costs nothing."
        )
    if response.status_code == 429:
        return "Fish Audio is getting too many requests from this account. Try again in a moment."
    if response.status_code == 400 and "reference" in said.lower():
        return "Fish Audio doesn't know this voice. Select another one in Settings > Voice."
    return f"Fish Audio returned HTTP {response.status_code}" + (f": {said}" if said else ".")
