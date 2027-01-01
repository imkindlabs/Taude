# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The natural voice that reads answers aloud: which ones there are, fetching them, and reading."""

from typing import Any, Optional

from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, Field

from auth.authentication import get_current_subject
from core.inference import natural_voice

router = APIRouter(dependencies = [Depends(get_current_subject)])


class SetupRequest(BaseModel):
    voice: str = Field(max_length = 40)


class SpeakRequest(BaseModel):
    text: str = Field(min_length = 1, max_length = natural_voice.MOST_LETTERS)
    voice: str = Field(default = natural_voice.DEFAULT_VOICE, max_length = 40)
    language: Optional[str] = Field(default = None, max_length = 35)


@router.get("")
def get_status() -> dict[str, Any]:
    return natural_voice.status()


@router.post("/setup")
def start_setup(payload: SetupRequest) -> dict[str, Any]:
    voice = natural_voice.VOICES.get(payload.voice)
    if voice is None:
        raise HTTPException(404, "This voice doesn't exist.")
    try:
        natural_voice.setup.start(voice)
    except natural_voice.VoiceUnavailable as exc:
        raise HTTPException(409, str(exc)) from exc
    return natural_voice.status()


@router.delete("/setup")
def cancel_setup() -> dict[str, Any]:
    natural_voice.setup.cancel()
    return natural_voice.status()


@router.delete("")
def remove() -> dict[str, Any]:
    try:
        natural_voice.remove()
    except natural_voice.VoiceUnavailable as exc:
        raise HTTPException(409, str(exc)) from exc
    return natural_voice.status()


@router.post("/speak")
def speak(payload: SpeakRequest) -> Response:
    return spoken(payload.text, payload.voice, payload.language)


def spoken(text: str, voice: str, language: Optional[str]) -> Response:
    """409: this voice cannot, the reader has to take another one."""
    from core.inference.audio_cpp_server import AudioCppRequestError, AudioCppUnavailableError

    try:
        sound = natural_voice.speak(text, voice, language)
    except (natural_voice.VoiceUnavailable, AudioCppUnavailableError, AudioCppRequestError) as exc:
        raise HTTPException(409, str(exc)) from exc
    return Response(sound, media_type = "audio/wav", headers = {"Cache-Control": "no-store"})
