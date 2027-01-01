# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Reads answers aloud in a natural voice, on the processor, so the chat model keeps the graphics card.

The engine and the voices are fetched once, on request, into a folder of their own. The engine only
runs while something is being read, and is stopped moments later: its memory is not held for nothing.
"""

from __future__ import annotations

import hashlib
import io
import re
import shutil
import sys
import threading
import time
import wave
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Optional

from loggers import get_logger

logger = get_logger(__name__)

REPO = "audio-cpp/audio.cpp-gguf"
# It starts again in well under a second, so it need not wait around.
IDLE_SECONDS = 15.0
MOST_LETTERS = 2000
# The engine's download, unpacked it is larger. Only for showing how far along things are.
ENGINE_BYTES = 33_500_000
# In a row without a single new byte.
ATTEMPTS = 6


class VoiceUnavailable(RuntimeError):
    """The voice cannot read this; the reader takes the computer's own voice."""


@dataclass(frozen = True)
class Voice:
    id: str
    name: str
    model: str
    woman: bool


@dataclass(frozen = True)
class Model:
    family: str
    file: str
    size: int
    sha256: str
    languages: frozenset[str]


MODELS = {
    "pocket": Model(
        "pocket_tts",
        "PocketTTS-GGUF/english/pocket-tts-english-q8_0.gguf",
        127_867_968,
        "3f71cf6a51f93c2f2e554e98970a3f49fb9a98d0c64bed5a815e65be3d2ff588",
        frozenset({"en"}),
    ),
    "supertonic": Model(
        "supertonic",
        "Supertonic-3-GGUF/supertonic-3-q8_0.gguf",
        193_181_124,
        "9afe45ae82a5ffa0a4f0ec4d375ad280a7a2c126e8e1d0699d90514eabc7b918",
        frozenset(
            "ar bg cs da de el en es et fi fr hi hr hu id it ja ko lt lv nl pl pt ro ru sk sl sv tr uk vi".split()
        ),
    ),
}

VOICES = {
    voice.id: voice
    for voice in (
        *(
            Voice(name.lower(), name, "pocket", woman)
            for name, woman in (
                ("Alba", True), ("Anna", True), ("Eve", True), ("Jane", True), ("Mary", True),
                ("George", False), ("Michael", False), ("Paul", False),
            )
        ),
        *(
            Voice(f"{kind.lower()}{number}", f"{kind}{number}", "supertonic", kind == "F")
            for kind in "FM"
            for number in range(1, 6)
        ),
    )
}
DEFAULT_VOICE = "alba"

# Pocket keeps each speaker in a small file beside the model.
SPEAKERS = {
    "alba": (6_194_424, "69c32db63ca56843d994f81f343f62e0bf2d73f7e4c9bc73e44bb1110b1d8845"),
    "anna": (7_816_440, "5ea82f78db006c9fd34e32ddd5aae82674b5b32646097977436458d00af80dfa"),
    "eve": (6_538_488, "ea9c2faf862a6c9d2cb61910fdf02842ae56940382cc8c1000fdb1b43269692b"),
    "george": (6_243_576, "0c1c6c57c55a98d81254b33728150c7776f40647fe95258d1a6c1a02780b5d02"),
    "jane": (7_374_072, "37386227ca8ec5bf1b8e516c13d132ce5ff5437a304fe90129a1c62f41d9a008"),
    "mary": (6_194_424, "a8f2adf260cab966fe0a113d6b549d6efdeaa79de544ae0ff34b5b6a41445a59"),
    "michael": (7_275_768, "8937f724ac4719b9aa51ea0ba1f18f9de0af7a663ad6263558266c1a53c9722d"),
    "paul": (6_980_856, "ed7a019168f94dfe77009f1b0de59387abc6fbb0db954d38ce722ecb77da61aa"),
}


def folder() -> Path:
    from utils.paths.storage_roots import studio_root

    return studio_root() / "voice"


def _speaker_file(voice: Voice) -> str:
    return f"PocketTTS-GGUF/english/embeddings/{voice.id}.safetensors"


def _files(voice: Voice) -> list[tuple[str, int, str]]:
    model = MODELS[voice.model]
    files = [(model.file, model.size, model.sha256)]
    if voice.id in SPEAKERS:
        files.append((_speaker_file(voice), *SPEAKERS[voice.id]))
    return files


def _here(name: str, size: int) -> bool:
    try:
        return (folder() / "models" / name).stat().st_size == size
    except OSError:
        return False


def _engine() -> Optional[Path]:
    """This module's own engine, or the one the Audio page already installed."""
    name = "audiocpp_server.exe" if sys.platform == "win32" else "audiocpp_server"
    # Only a finished install is moved into place, so a file that is there is whole.
    own = next(iter(sorted((folder() / "engine").rglob(name))), None) if (folder() / "engine").is_dir() else None
    if own is not None:
        return own
    from core.inference.audio_cpp_server import find_audio_cpp_server_binary

    found = find_audio_cpp_server_binary()
    return Path(found) if found else None


def missing_bytes(voice: Voice, engine: bool = True) -> int:
    rest = sum(size for name, size, _ in _files(voice) if not _here(name, size))
    return rest + (ENGINE_BYTES if engine and _engine() is None else 0)


def is_ready(voice: Voice) -> bool:
    return missing_bytes(voice) == 0


def here() -> list[Voice]:
    """The voices that can read right now, the one that was fetched last first."""

    def fetched(voice: Voice) -> float:
        try:
            return max((folder() / "models" / name).stat().st_mtime for name, _, _ in _files(voice))
        except OSError:
            return 0.0

    return sorted((voice for voice in VOICES.values() if is_ready(voice)), key = fetched, reverse = True)


def reads(voice: Voice, language: Optional[str]) -> Voice:
    """[voice] itself, or one like it that speaks [language]."""
    code = (language or "en").replace("_", "-").split("-")[0].lower()
    if code in MODELS[voice.model].languages:
        return voice
    if code in MODELS["supertonic"].languages:
        return VOICES["f1" if voice.woman else "m1"]
    raise VoiceUnavailable("No natural voice is available for this language yet.")


# --- fetching ---------------------------------------------------------------


class _Setup:
    """One download at a time. It goes on where it stopped, also after a restart."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._stop = threading.Event()
        self._thread: Optional[threading.Thread] = None
        self.voice: Optional[str] = None
        self.total = 0
        self.error: Optional[str] = None

    def running(self) -> bool:
        return self._thread is not None and self._thread.is_alive()

    def state(self) -> dict[str, Any]:
        running = self.running()
        voice = VOICES.get(self.voice or "")
        done = max(0, self.total - missing_bytes(voice) + _partly()) if running and voice else 0
        return {
            "running": running,
            "voice": self.voice,
            "done": min(done, self.total),
            "total": self.total,
            "error": None if running else self.error,
        }

    def start(self, voice: Voice) -> None:
        with self._lock:
            if self.running():
                if self.voice == voice.id:
                    return
                raise VoiceUnavailable("Another voice is still being downloaded.")
            self._stop.clear()
            self.voice, self.error, self.total = voice.id, None, missing_bytes(voice)
            self._thread = threading.Thread(target = self._run, args = (voice,), name = "voice-setup", daemon = True)
            self._thread.start()

    def cancel(self) -> None:
        """What has arrived stays, for the next try."""
        self._stop.set()
        thread = self._thread
        if thread is not None:
            thread.join(timeout = 5)

    def _run(self, voice: Voice) -> None:
        try:
            free = shutil.disk_usage(_made(folder())).free
            if free < missing_bytes(voice) * 2:
                raise VoiceUnavailable("There isn't enough disk space for the voice.")
            for name, size, digest in _files(voice):
                if not _here(name, size):
                    self._keep_trying(lambda: _fetch(name, size, digest, self._stop))
            if _engine() is None:
                self._keep_trying(_fetch_engine)
        except _Stopped:
            pass
        except Exception as exc:  # noqa: BLE001 - said on the settings page
            logger.warning("The natural voice could not be set up: %s", exc)
            self.error = str(exc) or type(exc).__name__

    def _keep_trying(self, step: Any) -> None:
        """A slow line drops often: only tries that bring nothing count."""
        tries, most = 0, _partly()
        while True:
            if self._stop.is_set():
                raise _Stopped
            try:
                return step()
            except (_Stopped, VoiceUnavailable):
                raise
            except Exception as exc:  # noqa: BLE001 - tried again below
                reached = _partly()
                tries = 0 if reached > most else tries + 1
                most = max(most, reached)
                if tries >= ATTEMPTS:
                    raise
                logger.info("The voice download stopped (%s); going on", exc)
                self._stop.wait(min(30, 2 ** tries))


class _Stopped(Exception):
    pass


def _made(path: Path) -> Path:
    path.mkdir(parents = True, exist_ok = True)
    return path


def _partly() -> int:
    """Bytes of files that are still on their way."""
    total = 0
    for place, pattern in ((folder() / "models", "*.part"), (folder() / ".staging", "*")):
        try:
            total += sum(entry.stat().st_size for entry in place.rglob(pattern) if entry.is_file())
        except OSError:
            continue  # moved into place meanwhile
    return total


def _fetch(name: str, size: int, digest: str, stop: threading.Event) -> None:
    import httpx
    from huggingface_hub import hf_hub_url

    target = folder() / "models" / name
    part = target.with_name(target.name + ".part")
    _made(target.parent)
    have = part.stat().st_size if part.is_file() else 0
    if have > size:
        part.unlink()
        have = 0
    if have < size:
        headers = {"Range": f"bytes={have}-"} if have else {}
        with httpx.stream("GET", hf_hub_url(REPO, name), headers = headers, follow_redirects = True, timeout = 30) as answer:
            answer.raise_for_status()
            # Not every server goes on where it stopped; this one sent it all again.
            with part.open("ab") if have and answer.status_code == 206 else part.open("wb") as sink:
                for block in answer.iter_bytes(1 << 16):
                    if stop.is_set():
                        raise _Stopped
                    sink.write(block)
    found = hashlib.sha256()
    with open(part, "rb") as source:
        while block := source.read(1 << 20):
            found.update(block)
    if part.stat().st_size < size:
        raise ConnectionError("the download ended early")
    if found.hexdigest() != digest:
        part.unlink()
        raise RuntimeError(f"{Path(name).name} was damaged during the download")
    part.replace(target)


def _fetch_engine() -> None:
    from utils.audio_cpp_update import _installer

    # Built for the processor, except on a Mac, where one build does both.
    _installer().install(
        install_dir = folder() / "engine", accelerator = "auto" if sys.platform == "darwin" else "cpu"
    )
    if _engine() is None:
        raise RuntimeError("The voice engine couldn't be installed.")


setup = _Setup()


# --- reading ----------------------------------------------------------------


class _Reader:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._server: Any = None
        self._model: Optional[str] = None
        self._timer: Optional[threading.Timer] = None

    def read(self, text: str, voice: Voice, language: str) -> bytes:
        with self._lock:
            self._keep()
            try:
                server = self._running(voice.model)
                body: dict[str, Any] = {"model": server.model_id, "input": text, "voice": voice.id if voice.model == "pocket" else voice.name}
                if voice.model == "supertonic":
                    body["language"] = language
                return server.post_json("/v1/audio/speech", body)[1]
            finally:
                self._timer = threading.Timer(IDLE_SECONDS, self._idle)
                self._timer.daemon = True
                self._timer.start()

    def stop(self) -> None:
        with self._lock:
            self._keep()
            self._end()

    def _running(self, name: str) -> Any:
        if self._server is not None and self._model == name and self._server.alive():
            return self._server
        self._end()
        from core.inference.audio_cpp_server import AudioCppServer

        engine = _engine()
        if engine is None:
            raise VoiceUnavailable("The natural voice is not downloaded yet.")
        model = MODELS[name]
        self._server = AudioCppServer.start(
            _served(name, model), str(folder() / "models" / model.file), force_cpu = True, binary = str(engine)
        )
        self._model = name
        return self._server

    def _keep(self) -> None:
        if self._timer is not None:
            self._timer.cancel()
            self._timer = None

    def _end(self) -> None:
        server, self._server, self._model = self._server, None, None
        if server is not None:
            server.stop()

    def _idle(self) -> None:
        with self._lock:
            # A reading that began while this waited has set a timer of its own.
            if self._timer is threading.current_thread():
                self._timer = None
                self._end()


def _served(name: str, model: Model) -> Any:
    from core.inference.audio_cpp_models import AudioCppModel, AudioCppVariant, RepoFile

    file = RepoFile(model.file, model.size)
    variant = AudioCppVariant("Q8_0", (file,), model.file)
    return AudioCppModel(
        id = f"voice-{name}", repo_id = None, folder = "", display_name = name, family = model.family,
        task = "tts", server_task = "tts", variant = variant, variants = (variant,), default_variant = "Q8_0",
    )


reader = _Reader()


# Signs a model turned out not to know, such as an integral sign: it refuses the whole text because of one.
_unsaid: dict[str, dict[int, str]] = {name: {} for name in MODELS}
_NO_ENTRY = re.compile(r"no entry for codepoint (\d+)")


def _without_odd_signs(text: str, voice: Voice, code: str) -> bytes:
    from core.inference.audio_cpp_server import AudioCppRequestError

    unsaid = _unsaid[voice.model]
    while True:
        said = " ".join(text.translate(unsaid).split())
        if not any(letter.isalnum() for letter in said):
            return _silence()
        try:
            return reader.read(said, voice, code)
        except AudioCppRequestError as exc:
            odd = _NO_ENTRY.search(str(exc))
            # Every round takes a sign away, so this ends.
            if odd is None or odd[1] == "32" or chr(int(odd[1])) not in said:
                raise
            unsaid[int(odd[1])] = " "


def _silence() -> bytes:
    """A short pause, for a line that is nothing but signs."""
    out = io.BytesIO()
    with wave.open(out, "wb") as sound:
        sound.setnchannels(1)
        sound.setsampwidth(2)
        sound.setframerate(24_000)
        sound.writeframes(bytes(2 * 6_000))
    return out.getvalue()


def speak(text: str, voice_id: str, language: Optional[str] = None) -> bytes:
    """[text] as a WAV file."""
    voice = reads(VOICES.get(voice_id) or VOICES[DEFAULT_VOICE], language)
    if not is_ready(voice):
        raise VoiceUnavailable("The natural voice is not downloaded yet.")
    code = (language or "en").replace("_", "-").split("-")[0].lower()
    return _without_odd_signs(text[:MOST_LETTERS], voice, code)


def status() -> dict[str, Any]:
    engine = 0 if _engine() else ENGINE_BYTES
    return {
        "voices": [
            {
                "id": voice.id,
                "name": voice.name,
                "woman": voice.woman,
                "languages": sorted(MODELS[voice.model].languages),
                "missing": missing_bytes(voice, engine = False) + engine,
            }
            for voice in VOICES.values()
        ],
        "setup": setup.state(),
        "size": _size(),
    }


def _size() -> int:
    if not folder().is_dir():
        return 0
    return sum(entry.stat().st_size for entry in folder().rglob("*") if entry.is_file())


def remove() -> None:
    """Every downloaded voice and the engine, to have the space back."""
    setup.cancel()
    reader.stop()
    for attempt in range(5):
        shutil.rmtree(folder(), ignore_errors = True)
        if not folder().exists():
            return
        time.sleep(0.2 * (attempt + 1))  # Windows lets go of a stopped program's files a moment later
    raise VoiceUnavailable("Some of the voice files are still in use. Try again in a moment.")
