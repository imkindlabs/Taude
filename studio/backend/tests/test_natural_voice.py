# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The natural voice: what is fetched, what goes on after a dropped line, and when its memory is given back."""

import hashlib
import io
import os
import threading
import wave
from contextlib import contextmanager
from types import SimpleNamespace

import pytest
from fastapi import HTTPException

from core.inference import audio_cpp_server
from core.inference import natural_voice as voice
from routes import voice as routes

BODY = bytes(range(256)) * 1024
DIGEST = hashlib.sha256(BODY).hexdigest()


@pytest.fixture
def home(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    monkeypatch.setattr(audio_cpp_server, "find_audio_cpp_server_binary", lambda: None)
    monkeypatch.setattr(voice, "_files", lambda one: [(f"{one.model}.gguf", len(BODY), DIGEST)])
    monkeypatch.setattr(voice, "setup", voice._Setup())
    monkeypatch.setattr(voice, "reader", voice._Reader())
    yield tmp_path / "voice"
    voice.setup.cancel()
    voice.reader.stop()


def _engine_at(home):
    name = "audiocpp_server.exe" if voice.sys.platform == "win32" else "audiocpp_server"
    (home / "engine" / "bin").mkdir(parents = True)
    (home / "engine" / "bin" / name).write_bytes(b"x")


def _line(monkeypatch, pieces, asked):
    """A line that hands over one of [pieces] per try and then drops."""
    import httpx

    @contextmanager
    def stream(method, url, headers, **_):
        start = int(headers.get("Range", "bytes=0-")[6:-1])
        asked.append(start)
        end = start + pieces.pop(0) if pieces else len(BODY)

        def body(_size):
            yield BODY[start:end]
            if end < len(BODY):
                raise httpx.ReadError("dropped")

        yield SimpleNamespace(status_code = 206 if start else 200, raise_for_status = lambda: None, iter_bytes = body)

    monkeypatch.setattr(httpx, "stream", stream)
    monkeypatch.setattr(voice, "min", lambda *_: 0, raising = False)


def test_a_dropped_download_goes_on_where_it_stopped(home, monkeypatch):
    _engine_at(home)
    asked = []
    _line(monkeypatch, [1000] * 12, asked)
    voice.setup.start(voice.VOICES["alba"])
    voice.setup._thread.join(30)
    assert voice.setup.error is None
    assert asked == [1000 * at for at in range(13)]
    assert voice.is_ready(voice.VOICES["alba"]) and voice._partly() == 0


def test_a_line_that_brings_nothing_ends_with_its_reason(home, monkeypatch):
    _engine_at(home)
    _line(monkeypatch, [500] + [0] * 20, [])
    voice.setup.start(voice.VOICES["alba"])
    voice.setup._thread.join(30)
    state = voice.setup.state()
    assert (state["running"], state["error"]) == (False, "dropped")
    # What came stays for the next try.
    assert voice._partly() == 500


def test_a_damaged_file_is_never_used(home, monkeypatch):
    _engine_at(home)
    monkeypatch.setattr(voice, "_files", lambda one: [("pocket.gguf", len(BODY), "0" * 64)])
    _line(monkeypatch, [], [])
    monkeypatch.setattr(voice, "ATTEMPTS", 1)
    voice.setup.start(voice.VOICES["alba"])
    voice.setup._thread.join(30)
    assert "damaged" in voice.setup.error
    assert not voice.is_ready(voice.VOICES["alba"])


@pytest.fixture
def engine(home, monkeypatch):
    _engine_at(home)
    (home / "models").mkdir()
    for name in ("pocket", "supertonic"):
        (home / "models" / f"{name}.gguf").write_bytes(BODY)
    began, ended, said = [], [], []

    class Server:
        model_id = "v"

        def __init__(self, family):
            self.family = family
            self.up = True

        def alive(self):
            return self.up

        def stop(self):
            self.up = False
            ended.append(self.family)

        def post_json(self, path, body):
            said.append((self.family, body["voice"], body.get("language")))
            return "audio/wav", b"RIFF"

    def start(model, path, force_cpu, binary):
        assert force_cpu
        began.append(model.family)
        return Server(model.family)

    monkeypatch.setattr(audio_cpp_server.AudioCppServer, "start", start)
    return SimpleNamespace(began = began, ended = ended, said = said)


def test_one_engine_reads_and_another_language_gets_a_like_voice(engine):
    for who, language in (("alba", "en-GB"), ("alba", None), ("alba", "de"), ("george", "fr"), ("f3", "en")):
        assert voice.speak("Hi", who, language) == b"RIFF"
    assert engine.said == [
        ("pocket_tts", "alba", None), ("pocket_tts", "alba", None),
        ("supertonic", "F1", "de"), ("supertonic", "M1", "fr"), ("supertonic", "F3", "en"),
    ]
    assert engine.began == ["pocket_tts", "supertonic"] and engine.ended == ["pocket_tts"]


def test_its_memory_is_given_back_after_a_moment(engine, monkeypatch):
    monkeypatch.setattr(voice, "IDLE_SECONDS", 0.05)
    voice.speak("Hi", "alba", "en")
    gone = threading.Event()
    for _ in range(100):
        if engine.ended:
            break
        gone.wait(0.02)
    assert engine.ended == ["pocket_tts"]
    voice.speak("Hi", "alba", "en")
    assert engine.began == ["pocket_tts"] * 2


def test_what_it_cannot_read_is_left_to_the_computers_own_voice(home, engine):
    for language, words in (("zh", "language"), ("de", None)):
        if words:
            with pytest.raises(HTTPException) as refused:
                routes.speak(routes.SpeakRequest(text = "Hi", voice = "alba", language = language))
            assert refused.value.status_code == 409 and words in refused.value.detail
    (home / "models" / "supertonic.gguf").unlink()
    with pytest.raises(HTTPException) as refused:
        routes.speak(routes.SpeakRequest(text = "Hi", voice = "alba", language = "de"))
    assert "not downloaded" in refused.value.detail


def test_one_odd_sign_does_not_cost_the_rest_its_voice(engine, monkeypatch):
    asked = []

    def read(text, one, code):
        asked.append(text)
        for letter in text:
            if letter in "∫△":
                raise audio_cpp_server.AudioCppRequestError(500, f"Supertonic unicode indexer has no entry for codepoint {ord(letter)}")
        return b"RIFF"

    monkeypatch.setattr(voice, "_unsaid", {name: {} for name in voice.MODELS})
    monkeypatch.setattr(voice.reader, "read", read)
    assert voice.speak("The ∫ of △ is 1.", "f1", "en") == b"RIFF"
    assert asked[-1] == "The of is 1." and len(asked) == 3
    # What it learned holds for the next text, and only for this model.
    assert voice.speak("Again ∫ here", "f2", "en") == b"RIFF" and len(asked) == 4
    assert voice._unsaid["pocket"] == {}
    # Nothing to say is a pause, and not an error that ends the reading.
    with wave.open(io.BytesIO(voice.speak("∫ △ —", "f1", "en"))) as pause:
        assert 0.1 < pause.getnframes() / pause.getframerate() < 0.5
    assert len(asked) == 4

    def broken(text, one, code):
        raise audio_cpp_server.AudioCppRequestError(500, "out of memory")

    monkeypatch.setattr(voice.reader, "read", broken)
    with pytest.raises(audio_cpp_server.AudioCppRequestError):
        voice.speak("Hello", "f1", "en")


def test_a_linked_phone_gets_a_voice_that_is_here(home, engine, monkeypatch):
    from routes import linked_devices as phone

    monkeypatch.setattr(voice, "_files", lambda one: [(f"{one.id if one.model == 'pocket' else one.model}.gguf", len(BODY), DIGEST)])
    for name, fetched in (("alba", 100), ("george", 200)):
        (home / "models" / f"{name}.gguf").write_bytes(BODY)
        os.utime(home / "models" / f"{name}.gguf", (fetched, fetched))
    (home / "models" / "supertonic.gguf").unlink()
    # The one that was fetched last is the one its owner went for last.
    told = phone.natural_voices({})["voices"]
    assert [(one["id"], one["english"]) for one in told] == [("george", True), ("alba", True)]
    for asked in (None, "alba", "gone"):
        assert phone.speak(phone.SpeakRequest(text = "Hi", voice = asked), {}).body == b"RIFF"
    assert [who for _, who, _ in engine.said] == ["george", "alba", "george"]
    # Nothing here speaks German: the phone reads it itself.
    with pytest.raises(HTTPException) as refused:
        phone.speak(phone.SpeakRequest(text = "Hallo", language = "de"), {})
    assert refused.value.status_code == 409
    for name in ("alba", "george"):
        (home / "models" / f"{name}.gguf").unlink()
    assert phone.natural_voices({}) == {"voices": []}
    with pytest.raises(HTTPException) as refused:
        phone.speak(phone.SpeakRequest(text = "Hi"), {})
    assert refused.value.status_code == 409


def test_removing_gives_the_space_back(home, engine):
    voice.speak("Hi", "alba", "en")
    assert routes.get_status()["size"] > 0
    left = routes.remove()
    assert engine.ended == ["pocket_tts"] and left["size"] == 0 and not home.exists()
    assert all(one["missing"] >= voice.ENGINE_BYTES for one in left["voices"])


def test_every_voice_names_its_files():
    for one in voice.VOICES.values():
        for name, size, digest in voice._files(one):
            assert size > 0 and len(digest) == 64 and name.startswith(("PocketTTS", "Supertonic"))
        assert len(voice._files(one)) == (2 if one.model == "pocket" else 1)
