# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A note on public servers tells a device far away where this computer is after a restart."""

import asyncio
import struct
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

from core.computers import line
from core.linked_devices import link, note

KEY = bytes(range(32))
FAR = "https://quiet-fox-1.trycloudflare.com"
HOME = "http://192.168.1.5:8461"


def raw_key(place):
    number = 0
    for letter in place:
        number = number << 5 | note._LETTERS.index(letter)
    assert number & 15 == 0
    return (number >> 4).to_bytes(32, "big")


class Shelf:
    """A server that is as strict as the real ones."""

    def __init__(self):
        self.notes, self.asked, self.down = {}, [], False
        shelf = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *_):
                pass

            def _say(self, status, body = b""):
                self.send_response(status)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def do_GET(self):
                shelf.asked.append(("GET", self.path[1:]))
                held = shelf.notes.get(self.path[1:])
                self._say(500 if shelf.down else 200 if held else 404, held or b"")

            def do_PUT(self):
                body = self.rfile.read(int(self.headers["Content-Length"]))
                shelf.asked.append(("PUT", self.path[1:]))
                self._say(500 if shelf.down else shelf.take(self.path[1:], body))

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target = self.server.serve_forever, daemon = True).start()
        self.url = f"http://127.0.0.1:{self.server.server_port}"

    def take(self, place, body):
        if len(body) > 1072:
            return 413
        number, packet = struct.unpack_from(">Q", body, 64)[0], body[72:]
        try:
            Ed25519PublicKey.from_public_bytes(raw_key(place)).verify(
                body[:64], f"3:seqi{number}e1:v{len(packet)}:".encode() + packet)
        except InvalidSignature:
            return 400
        had = self.notes.get(place)
        if had and struct.unpack_from(">Q", had, 64)[0] >= number:
            return 409
        self.notes[place] = body
        return 204


@pytest.fixture
def shelves(monkeypatch):
    made = [Shelf(), Shelf()]
    monkeypatch.setattr(note, "SERVERS", tuple(shelf.url for shelf in made))
    yield made
    for shelf in made:
        shelf.server.shutdown()
        shelf.server.server_close()


def until(done, seconds = 10):
    end = time.monotonic() + seconds
    while not done():
        assert time.monotonic() < end, "waited too long"
        time.sleep(0.01)


def test_the_place_is_the_same_on_both_ends():
    # android/app/src/test/java/app/taude/NoteTest.kt opens a note made for this key.
    place = note.place(KEY)
    assert place == "x6xrgewhp61hupjkem9j4qixdmk8ty97d4ewz3n5czugsfq5ykyo"
    assert note.place(b"\1" * 32) != place


def test_the_packet_is_an_answer_of_the_dns():
    message = pytest.importorskip("dns.message")
    made = message.from_wire(note.write(KEY, [FAR, HOME], 7)[72:])
    (record,) = made.answer
    assert record.name.to_text() == f"_bleep.{note.place(KEY)}."
    assert record.ttl == 300 and record.rdtype == 16
    assert not made.question and not made.authority and not made.additional


def test_only_the_right_key_opens_it():
    made = note.write(KEY, [FAR, HOME], 7)
    assert note.read(KEY, made) == (7, [FAR, HOME])
    assert FAR.encode() not in made
    for wrong in (made[:-1], made[:80], b"", made[:-9] + b"AAAAAAAAA"):
        with pytest.raises(ValueError):
            note.read(KEY, wrong)
    with pytest.raises(ValueError):
        note.read(b"\1" * 32, made)


def test_a_note_never_gets_too_long():
    many = [FAR, *(f"http://10.20.30.{i}:8461" for i in range(100, 160))]
    made = note.write(KEY, many, 7)
    assert len(made) <= 1072
    told = note.read(KEY, made)[1]
    assert told == many[: len(told)] and len(told) > 10


def test_it_lies_on_both_servers_and_the_newest_counts(shelves):
    assert note.leave([KEY, b"\1" * 32], [FAR])
    assert all(len(shelf.notes) == 2 for shelf in shelves)
    assert note.look(KEY) == [FAR]
    shelves[1].down = True
    assert note.leave([KEY], ["https://b.example"])
    shelves[1].down = False
    # One of them still has the old one.
    assert note.look(KEY) == ["https://b.example"]
    shelves[0].down = True
    assert note.look(KEY) == [FAR]
    shelves[1].down = True
    assert note.look(KEY) == []
    assert not note.leave([KEY], [FAR])


def test_a_clock_that_was_ahead_does_not_keep_it_from_writing(shelves):
    ahead = int(time.time() * 1_000_000) + 86_400_000_000
    for shelf in shelves:
        assert shelf.take(note.place(KEY), note.write(KEY, ["https://old.example"], ahead)) == 204
    assert note.leave([KEY], [FAR])
    assert note.look(KEY) == [FAR]


def test_it_is_written_again_when_the_address_changes_and_before_it_is_forgotten(shelves, monkeypatch):
    monkeypatch.setattr(note, "_LOOK_SECONDS", 0.05)
    monkeypatch.setattr(note, "_AGAIN_SECONDS", 0.3)
    monkeypatch.setattr(note, "_PAUSES", (0.1,))
    where = []
    notes = note.Notes(lambda: [KEY], lambda: list(where))
    try:
        notes.moved()
        time.sleep(0.2)
        assert not shelves[0].asked, "without a way in from anywhere nothing is written"
        where[:] = [FAR]
        notes.moved()
        until(lambda: note.look(KEY) == [FAR])
        first = shelves[0].notes[note.place(KEY)]
        until(lambda: shelves[0].notes[note.place(KEY)] != first)
        for shelf in shelves:
            shelf.down = True
        where[:] = ["https://b.example"]
        notes.moved()
        time.sleep(0.3)
        for shelf in shelves:
            shelf.down = False
        until(lambda: note.look(KEY) == ["https://b.example"])
    finally:
        notes.stop()
        notes._thread.join(10)
    assert not notes._thread.is_alive()


def test_the_way_from_anywhere_leaves_notes_for_its_devices_only(shelves, tmp_path, monkeypatch):
    from core.linked_devices import access, box
    from storage import linked_devices_db as devices

    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path))
    devices.reset_for_tests()
    keys = [box.new_key(), box.new_key()]
    for key, level in zip(keys, (access.FULL, access.ALL)):
        devices.add(subject = "unsloth", name = "x", model = "", platform = "", level = level, key = key)
    assert link._note_keys() == [keys[0]]
    assert link._from_anywhere() == []

    class Open:
        url = FAR

    monkeypatch.setattr(link, "_tunnel", Open())
    monkeypatch.setattr(link, "_addresses", ["192.168.1.5"])
    monkeypatch.setattr(link, "_port", 8461)
    assert link._from_anywhere() == [FAR, HOME]


def test_a_phone_is_told_the_place_only_while_it_is_used(monkeypatch):
    from routes import linked_devices as routes
    from storage import linked_devices_db as devices

    monkeypatch.setattr(devices, "key_of", lambda _id: KEY)
    monkeypatch.setattr(link, "saved", lambda: {"on": True, "away": True})
    assert routes._note_place("00") == note.place(KEY)
    monkeypatch.setattr(link, "saved", lambda: {"on": True, "away": False})
    assert routes._note_place("00") is None


def test_another_computer_follows_the_note(shelves, monkeypatch):
    computer = line.Computer({"id": "00" * 8, "name": "Study", "addresses": [HOME], "ssh": None}, KEY)
    tried = []

    async def attempt(address):
        tried.append(address)
        if address != FAR:
            raise line.CutOff
        return address

    monkeypatch.setattr(computer, "_try", attempt)

    async def go():
        with pytest.raises(line.Unreachable):
            await computer.reach()
        assert tried == [HOME]
        assert not shelves[0].asked, "it was never to be reached from anywhere"
        computer.addresses.append("https://yesterday.trycloudflare.com")
        with pytest.raises(line.Unreachable):
            await computer.reach()
        assert shelves[0].asked
        tried.clear()
        note.leave([KEY], [FAR, HOME])
        with pytest.raises(line.Unreachable):
            await computer.reach()
        assert FAR not in tried, "the servers are not asked again and again"
        computer._noted_at -= 100
        assert await computer.reach() == FAR
        assert tried[-1] == FAR and computer.good == FAR

    asyncio.run(go())
