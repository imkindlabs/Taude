# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Each step of an answer drops the same old turns as the step before. In a chat of days, looking all of them up
again took half a minute a step, and wrote the whole chat to a file."""

from __future__ import annotations

import os

import pytest

from core.inference import cloud_compaction, compaction_transcript
from core.rag import conversation_archive as archive
from core.rag import store
from .test_conversation_archive import _fail_embedder, _save_thread

CHAT = "long-chat"


def _turns(count, start = 0):
    return [
        message
        for n in range(start, start + count)
        for message in (
            {"role": "user", "content": f"Question {n}"},
            {"role": "assistant", "content": f"Answer {n}"},
        )
    ]


@pytest.fixture
def reads(rag_home, rag_conn, stub_embeddings, monkeypatch):
    """How often the whole chat was read from the database."""
    seen = []
    positions = archive._transcript_positions
    monkeypatch.setattr(
        archive, "_transcript_positions", lambda *a, **k: seen.append(1) or positions(*a, **k)
    )
    monkeypatch.setattr(archive._PutAway, "_chats", type(archive._PutAway._chats)())
    return seen


def _put(messages, live = None, branch = None):
    return archive.archive_turns(CHAT, messages, live = live, branch = branch or messages)


def _held(conn):
    rows = conn.execute(
        "SELECT sha256, archive_ordinal FROM documents WHERE scope=? ORDER BY archive_ordinal",
        (store.conversation_archive_scope(CHAT),),
    ).fetchall()
    return [tuple(row) for row in rows]


def test_the_same_turns_are_looked_up_once(reads, rag_conn):
    turns = _turns(6)
    _save_thread(CHAT, turns)
    assert _put(turns[:8]) == 4
    held = _held(rag_conn)
    for _step in range(5):
        # A step has its own list, and may have its own copies.
        assert _put([dict(m) for m in turns[:8]]) == 0
    assert len(reads) == 1 and _held(rag_conn) == held


def test_only_what_is_new_is_put_away_and_it_ends_up_as_before(reads, rag_conn, monkeypatch):
    turns = _turns(9)
    _save_thread(CHAT, turns)
    looked_up = []
    render = archive._render_turn
    monkeypatch.setattr(archive, "_render_turn", lambda group: looked_up.append(len(group)) or render(group))
    _put(turns[:10])
    looked_up.clear()
    assert _put(turns[:16]) == 3
    assert len(looked_up) == 3
    bit_by_bit = _held(rag_conn)
    archive.delete_for_thread(CHAT)
    assert _put(turns[:16]) == 8
    assert _held(rag_conn) == bit_by_bit


def test_a_repeated_question_gets_its_second_copy(reads, rag_conn):
    turns = [*_turns(3), *_turns(1)]
    _save_thread(CHAT, turns)
    _put(turns[:4], live = turns[4:])
    assert _put(turns, live = []) == 2
    assert len(_held(rag_conn)) == 4


def test_a_step_may_ask_for_the_summarised_turns_and_for_the_others(reads, rag_conn):
    turns = _turns(8)
    _save_thread(CHAT, turns)
    for steps, wrote in ((10, [3, 2]), (10, [0, 0]), (12, [1, 0]), (12, [0, 0])):
        # Those after the summary first, then all of them: as a step does.
        now = turns[:steps]
        assert [_put(now[4:], branch = turns), _put(now, branch = turns)] == wrote
    # The first time both, and then only for the turn that is new.
    assert len(reads) == 4


def test_the_next_answer_starts_where_the_last_one_was(reads, rag_conn):
    turns = _turns(8)
    _save_thread(CHAT, turns)
    _put(turns[:8], branch = turns[:12])
    # Saved, the end of an answer does not look quite as it did while it was given.
    later = [*turns[:11], {"role": "assistant", "content": "Answer 5, as it was saved"}, *turns[12:]]
    assert _put(turns[:8], branch = later) == 0 and len(reads) == 1
    assert _put(later[:10], branch = later) == 1 and len(reads) == 2


def test_on_another_branch_and_back_the_turns_get_their_places_again(reads, rag_conn):
    from storage import studio_db

    first = _turns(4)
    second = [*_turns(1, 90), *_turns(1, 91), *first]

    def answer(branch):
        _save_thread(CHAT, branch)
        _put(branch[-8:-2], branch = branch)
        return dict(_held(rag_conn))

    def rows():
        return len(studio_db.list_chat_messages(CHAT))

    there = answer(first)
    assert rows() == 8
    moved = answer(second)
    assert rows() == 12 and there.keys() == moved.keys() and there != moved
    archive._PutAway._chats.clear()
    assert answer(second) == moved


@pytest.mark.parametrize("change", ["edited", "removed", "deleted", "fewer"])
def test_everything_is_looked_up_again_when_something_else_changed(reads, rag_conn, change):
    turns = _turns(5)
    _save_thread(CHAT, turns)
    _put(turns[:8])
    now = [dict(m) for m in turns[:8]]
    if change == "edited":
        now[1]["content"] = "Another answer"
    elif change == "removed":
        store.delete_document(rag_conn, rag_conn.execute("SELECT id FROM documents LIMIT 1").fetchone()[0])
        rag_conn.commit()
    elif change == "deleted":
        archive.delete_for_thread(CHAT)
    else:
        now = now[:6]
    wrote = _put(now)
    assert len(reads) == 2
    assert wrote == {"edited": 1, "removed": 1, "deleted": 4, "fewer": 0}[change]


def test_a_turn_that_has_grown_is_looked_up_as_a_whole(reads, rag_conn):
    call = {"id": "c", "function": {"name": "terminal", "arguments": "{}"}}
    turn = [
        {"role": "user", "content": "Look"},
        {"role": "assistant", "content": "", "tool_calls": [call]},
        {"role": "tool", "tool_call_id": "c", "content": "a file"},
    ]
    _save_thread(CHAT, _turns(1))
    _put(turn)
    _put([*turn, {"role": "assistant", "content": "One file."}])
    assert len(reads) == 2


def test_what_could_not_be_stored_is_tried_again(reads, rag_conn, monkeypatch):
    turns = _turns(4)
    _save_thread(CHAT, turns)
    monkeypatch.setenv("RAG_ARCHIVE_EMBED_MAX_CHUNKS", "1")
    wrote = [_put(turns) for _step in range(6)]
    assert sum(wrote) == 4 and wrote[-1] == 0
    # Until all are there, and then no more.
    assert len(reads) == 4


def test_an_embedder_that_fails_is_asked_again(reads, rag_conn, monkeypatch):
    turns = _turns(3)
    _save_thread(CHAT, turns)
    _fail_embedder(monkeypatch)
    _put(turns)
    _put(turns)
    assert len(reads) == 2


def test_without_the_model_the_words_are_kept_and_it_is_asked_for_now_and_then(reads, rag_conn, monkeypatch):
    from core.rag import embeddings

    def not_there(*_args, **_kwargs):
        raise embeddings.EmbeddingModelDownloadRequiredError("not downloaded")

    turns = _turns(3)
    _save_thread(CHAT, turns)
    monkeypatch.setattr(embeddings, "encode_with_identity", not_there)
    monkeypatch.setattr(embeddings, "token_counter", not_there)
    assert _put(turns) == 3
    assert _put(turns) == 0
    assert len(reads) == 1
    later = archive.time.monotonic() + archive._PutAway._WORDS_ONLY_S + 1
    monkeypatch.setattr(archive.time, "monotonic", lambda: later)
    _put(turns)
    assert len(reads) == 2


def test_the_file_with_the_chat_is_written_when_something_new_is_forgotten(tmp_path, monkeypatch):
    path = str(tmp_path / "transcript.md")
    monkeypatch.setattr(compaction_transcript, "path_for", lambda _thread: path)
    turns = _turns(6)
    written = []
    replace = compaction_transcript._replace_file
    monkeypatch.setattr(
        compaction_transcript, "_replace_file", lambda *a: written.append(1) or replace(*a)
    )

    def write(messages, forgotten):
        assert compaction_transcript.write(CHAT, messages, forgotten = messages[:forgotten]) == path
        return len(written)

    assert write(turns[:8], 4) == 1
    # A step later the chat is longer, and a little more of it is forgotten: the file has that already.
    assert write([dict(m) for m in turns[:10]], 4) == 1
    assert write(turns[:10], 8) == 1
    assert write(turns[:10], 9) == 2
    assert "Question 4" in open(path, encoding = "utf-8").read()
    edited = [{"role": "user", "content": "Another question"}, *turns[1:10]]
    assert write(edited, 2) == 3
    # A tool may write there too.
    with open(path, "a", encoding = "utf-8") as file:
        file.write("something else")
    assert write(edited, 2) == 4
    assert "something else" not in open(path, encoding = "utf-8").read()
    os.unlink(path)
    assert write(edited, 2) == 5
    # Asked for in so many words, as before.
    assert compaction_transcript.write(CHAT, edited) == path and len(written) == 6
    assert write(edited, 2) == 7


def test_a_saved_summary_is_compared_with_a_long_chat_once(monkeypatch):
    turns = _turns(50)
    full = []
    digest = cloud_compaction.messages_digest
    monkeypatch.setattr(cloud_compaction, "messages_digest", lambda m: full.append(1) or digest(m))
    monkeypatch.setattr(cloud_compaction, "_covered_digests", {})
    record = {"covered_messages": 40, "covered_digest": digest(turns[:40]), "summary": "s"}
    for _step in range(4):
        assert cloud_compaction.stored_summary(None, [dict(m) for m in turns], (record,)) is record
    assert len(full) == 1
    turns[3] = {**turns[3], "content": "edited"}
    assert cloud_compaction.stored_summary(None, turns, (record,)) is None
