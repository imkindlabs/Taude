# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Pull requests that open by themselves, and the turns that go out to repair their checks."""

import asyncio
import subprocess
import time
from types import SimpleNamespace

import pytest

from core import code_choices, project_git, project_pull, project_pull_auto
from core.linked_devices import short, turns
from routes import project_git as git_routes
from storage import studio_db

from .test_github_tool import (  # noqa: F401  (fixtures)
    TOKEN,
    ask,
    branch,
    folder,
    github,
    opened,
    pulls,
    shown_as_github,
)

FAILED = [{"id": 8, "name": "lint", "status": "completed", "conclusion": "failure", "output": {"title": "2 problems"}}]


@pytest.fixture
def chosen(monkeypatch):
    said = {"openPulls": "draft", "fixPulls": True}
    monkeypatch.setattr(code_choices, "_saved", said.get)
    return said


@pytest.fixture
def chat(branch, chosen, monkeypatch):
    """The chat whose turn made the commit on the branch."""
    studio_db.upsert_chat_project({"id": "p", "name": "Shop", "createdAt": 1, "updatedAt": 1})
    studio_db.upsert_chat_thread(
        {"id": "t1", "title": "Ticket closing", "modelType": "base", "projectId": "p", "createdAt": 1, "updatedAt": 1}
    )
    monkeypatch.setattr("routes.chat_history._project_files_root", lambda project: (str(branch), True))
    monkeypatch.setattr(turns, "loaded_model", lambda: {"id": "m", "tools": True, "vision": False})
    monkeypatch.setattr(project_pull, "_ROUND_SECONDS", 0.0)
    monkeypatch.setattr(project_pull_auto, "_app", object())
    project_pull_auto._fixing.clear()
    return branch


def _broken(github, chat):
    made = opened(chat)
    github.runs = FAILED
    return made


def _run(run_id = "r1", **more):
    return {"id": run_id, "threadId": "t1", "assistantMessageId": "a1", "createdAt": 0, **more}


def _on_github(github, *what):
    listed = ["git", "-C", str(github.bare("ada/shop")), *what]
    return subprocess.run(listed, capture_output = True, text = True).stdout.split("\n")


# --- Opening ------------------------------------------------------------------------------------


@pytest.mark.parametrize("how", ["draft", "ready"])
def test_new_commits_get_one_the_way_it_was_chosen(github, chat, chosen, how):
    chosen["openPulls"] = how
    made = project_pull_auto._open("t1", 0)
    assert (made["number"], made["title"]) == (1, "Close tickets from the corner")
    assert github.pulls[1]["draft"] is (how == "draft")
    assert project_pull.kept()["t1"]["number"] == 1
    # The next turn finds it there.
    assert project_pull_auto._open("t1", 0) is None and len(github.pulls) == 1


def test_nothing_opens_that_nobody_asked_for(github, chat, chosen):
    # What was committed before this turn is not its work.
    assert project_pull_auto._open("t1", int(time.time() * 1000) + 60_000) is None
    chosen["openPulls"] = "off"
    assert project_pull_auto._open("t1", 0) is None
    chosen["openPulls"] = "draft"
    ask(chat, "switch_branch", branch = "main")
    assert project_pull_auto._open("t1", 0) is None
    studio_db.update_chat_thread("t1", {"archived": True})
    assert project_pull_auto._open("t1", 0) is None
    assert not github.pulls


def test_only_a_finished_turn_of_the_owner_counts(chat, monkeypatch):
    seen = []

    async def open_for(run):
        seen.append(run["id"])

    monkeypatch.setattr(project_pull_auto, "_open_for", open_for)

    async def turns_end():
        for run_id, status in (("r1", "failed"), ("r2", "cancelled"), ("r3", "completed")):
            project_pull_auto.turn_ended(_run(run_id), status)
        monkeypatch.setattr(project_pull_auto, "is_owner_context", lambda: False)
        project_pull_auto.turn_ended(_run("r4"), "completed")
        await asyncio.gather(*project_pull_auto._jobs)

    asyncio.run(turns_end())
    assert seen == ["r3"]


# --- Fixing -------------------------------------------------------------------------------------


def test_failed_checks_are_looked_into(github, chat):
    _broken(github, chat)
    fix, why = project_pull_auto._next_fix()
    assert (fix.thread_id, fix.pull["number"], fix.root) == ("t1", 1, str(chat))
    assert "lint: failure" in why and "Why lint failed:\n2 problems" in why
    github.runs, github.told = [], [{"context": "ci/other", "state": "error", "description": "No disk left"}]
    assert "ci/other: error. No disk left" in project_pull_auto._next_fix()[1]


def test_it_waits_while_the_folder_is_not_what_was_checked(github, chat, monkeypatch):
    _broken(github, chat)
    before = (chat / "app.py").read_text()
    (chat / "app.py").write_text("half done\n")
    assert project_pull_auto._next_fix() is None
    (chat / "app.py").write_text(before)
    # A file git doesn't know is nothing half done.
    (chat / "notes.txt").write_text("mine\n")
    assert project_pull_auto._next_fix()[0].strangers == {"notes.txt", ".env"}
    monkeypatch.setattr(git_routes, "_replying", lambda project: ["t1"])
    assert project_pull_auto._next_fix() is None
    monkeypatch.setattr(git_routes, "_replying", lambda project: [])
    monkeypatch.setattr(turns, "_settings", lambda thread, model: {"permissionMode": "plan"})
    assert project_pull_auto._next_fix() is None
    monkeypatch.setattr(turns, "_settings", lambda thread, model: {})
    monkeypatch.setattr(turns, "loaded_model", lambda: None)
    assert project_pull_auto._next_fix() is None
    monkeypatch.setattr(turns, "loaded_model", lambda: {"id": "m", "tools": True, "vision": False})
    ask(chat, "switch_branch", branch = "main")
    assert project_pull_auto._next_fix() is None


def test_it_gives_up_after_a_few_tries_until_the_checks_pass_again(github, chat):
    made = _broken(github, chat)
    project_pull.keep_tries(made, 1, made["sha"])
    # The same commit fails the same way.
    assert project_pull_auto._next_fix() is None
    project_pull.keep_tries(made, project_pull_auto.TRIES - 1, "0" * 40)
    assert project_pull_auto._next_fix() is not None
    project_pull.keep_tries(made, project_pull_auto.TRIES, "0" * 40)
    assert project_pull_auto._next_fix() is None
    github.runs = [{"status": "completed", "conclusion": "success"}]
    assert project_pull_auto._next_fix() is None and project_pull.tries() == {}


def _start(monkeypatch, answer):
    monkeypatch.setattr(turns, "answer", answer)
    monkeypatch.setattr(project_pull_auto, "_request", lambda run_id, zone: None)
    asyncio.run(project_pull_auto._round())


def test_the_chat_is_told_what_failed_and_never_has_full_access(github, chat, monkeypatch):
    made = _broken(github, chat)
    asked = {}

    async def answer(turn, thread, message_id, request, subject, *, level, timezone):
        asked.update(run = turn.runId, message = message_id, level = level)

    _start(monkeypatch, answer)
    message = studio_db.get_chat_message("t1", asked["message"])
    assert "pull request #1 in ada/shop failed" in message["content"][0]["text"]
    assert message["metadata"]["auto"] == "checks" and "device" not in message["metadata"]
    assert "2 problems" in message["attachments"][0]["content"][0]["text"]
    assert asked["level"] == "chat" and asked["run"] in project_pull_auto._fixing
    assert project_pull.tries() == {("ada/shop", 1): (1, made["sha"])}


def test_without_a_model_it_was_no_try(github, chat, chosen, monkeypatch):
    _broken(github, chat)

    def no_model(turn):
        raise turns.TurnRefused("no_model", "No model is running on the computer.")

    monkeypatch.setattr(turns, "check_model", no_model)
    _start(monkeypatch, None)
    assert project_pull.tries() == {} and not project_pull_auto._fixing
    assert studio_db.list_chat_messages("t1") == []
    chosen["fixPulls"] = False
    monkeypatch.setattr(project_pull_auto, "_next_fix", lambda: pytest.fail("nobody asked for it"))
    _start(monkeypatch, None)


def _answered(*files):
    studio_db.upsert_chat_message(
        {
            "id": "a1",
            "threadId": "t1",
            "role": "assistant",
            "createdAt": 5,
            "content": [
                {"type": "tool-call", "toolCallId": f"c{at}", "toolName": "edit_file", "args": {"path": path}}
                for at, path in enumerate(files)
            ],
        }
    )


@pytest.fixture
def words(monkeypatch):
    said = {"reply": "Close the gate for good"}

    async def tell(*asked):
        if said["reply"] is None:
            raise turns.TurnRefused("no_answer", "The model didn't answer.")
        return said["reply"]

    monkeypatch.setattr(short, "ask", tell)
    monkeypatch.setattr(project_pull_auto, "_request", lambda run_id, zone: None)
    return said


@pytest.mark.parametrize("reply, title", [("Close the gate for good", "Close the gate for good"), (None, "Fix the failing checks")])
def test_the_fix_goes_to_the_pull_request_without_what_is_not_part_of_it(github, chat, words, reply, title):
    words["reply"] = reply
    # Where git knows no name, a commit gets the one of the GitHub account.
    for key in ("user.name", "user.email"):
        subprocess.run(["git", "config", "--unset", key], cwd = chat, check = True)
    _broken(github, chat)
    (chat / "notes.txt").write_text("mine\n")
    fix, _why = project_pull_auto._next_fix()
    (chat / "app.py").write_text("print('fixed')\n")
    (chat / "gate.py").write_text("shut = True\n")
    (chat / "whole.py").write_text("x = 1\n")
    (chat / "coverage.xml").write_text("<left behind/>\n")
    _answered("./gate.py", str(chat / "whole.py"), "notes.txt")
    asyncio.run(project_pull_auto._send(fix, _run()))
    assert _on_github(github, "log", "-1", "--format=%s", "sweet-gates")[0] == title
    # And the list knows at once that the pull request has moved on.
    asked = [pull["head"]["sha"] for pull in github.pulls.values()]
    assert project_pull.kept()["t1"]["sha"] == asked[0] and project_pull.kept()["t1"]["looked_at"] > fix.pull["looked_at"]
    sent = _on_github(github, "diff-tree", "--no-commit-id", "--name-only", "-r", "sweet-gates")
    assert [name for name in sent if name] == ["app.py", "gate.py", "whole.py"]
    assert project_git.differing(str(chat)) == ([], {"notes.txt", "coverage.xml", ".env"})


def test_nothing_is_sent_when_nothing_was_changed_or_it_is_over(github, chat, words):
    _broken(github, chat)
    fix, _why = project_pull_auto._next_fix()
    before = _on_github(github, "rev-parse", "sweet-gates")
    _answered()
    asyncio.run(project_pull_auto._send(fix, _run()))
    (chat / "app.py").write_text("print('fixed')\n")
    github.pulls[1]["merged"] = True
    asyncio.run(project_pull_auto._send(fix, _run()))
    assert _on_github(github, "rev-parse", "sweet-gates") == before
    assert project_git.differing(str(chat))[0] == ["app.py"]


def test_a_branch_that_was_changed_meanwhile_is_left_alone(github, chat, words):
    _broken(github, chat)
    fix, _why = project_pull_auto._next_fix()
    ask(chat, "create_branch", branch = "elsewhere")
    (chat / "app.py").write_text("print('fixed')\n")
    asyncio.run(project_pull_auto._send(fix, _run()))
    assert _on_github(github, "branch", "--list", "elsewhere") == [""]
    assert project_git.differing(str(chat))[0] == ["app.py"]


# --- Sending as it goes -------------------------------------------------------------------------


def _ends(status = "completed"):
    async def over():
        project_pull_auto.turn_ended(_run(), status)
        await asyncio.gather(*project_pull_auto._jobs)

    asyncio.run(over())


@pytest.fixture
def sending(github, chat, chosen, monkeypatch):
    """A project that has its work sent after every turn, on the main branch and as GitHub has it."""
    chosen["openPulls"] = "off"
    ask(chat, "switch_branch", branch = "main")
    studio_db.update_chat_project("p", {"sendsWork": True})
    read = []

    async def words(model, system, asked, *_):
        read.append(asked)
        return "Let the shop greet people"

    monkeypatch.setattr(short, "ask", words)
    return SimpleNamespace(folder = chat, read = read, main = _on_github(github, "rev-parse", "main")[0])


def test_the_work_of_every_turn_is_sent_on_a_branch_of_its_own(github, sending):
    (sending.folder / "app.py").write_text("print('welcome')\n")
    (sending.folder / "menu.txt").write_text("bread\n")
    _ends()
    assert project_git.state(str(sending.folder))["branch"] == "taude/ticket-closing"
    assert _on_github(github, "log", "-1", "--format=%s%n%an", "taude/ticket-closing")[:2] == ["Let the shop greet people", "ada"]
    assert "menu.txt" in _on_github(github, "ls-tree", "--name-only", "taude/ticket-closing")
    # The next turn goes on there, one that changed nothing sends nothing, and main is never touched.
    (sending.folder / "menu.txt").write_text("bread\nmilk\n")
    _ends("cancelled")
    assert _on_github(github, "log", "-1", "--format=%s", "taude/ticket-closing")[0] == "Work in progress"
    before = _on_github(github, "for-each-ref")
    _ends()
    assert _on_github(github, "for-each-ref") == before
    assert _on_github(github, "rev-parse", "main")[0] == sending.main
    assert len(sending.read) == 1


def test_a_secret_is_neither_sent_nor_shown_to_a_model(github, sending):
    (sending.folder / ".env").write_text("KEY=very-secret\n")
    _ends()
    # Nothing but the secret is new, so there is no branch for it either.
    assert project_git.state(str(sending.folder))["branch"] == "main" and sending.read == []
    (sending.folder / "app.py").write_text("print('welcome')\n")
    _ends()
    assert ".env" not in _on_github(github, "ls-tree", "--name-only", "taude/ticket-closing")
    assert len(sending.read) == 1 and "very-secret" not in sending.read[0] and "welcome" in sending.read[0]


def test_what_a_tool_made_stays_here_and_whoever_looks_on_hears_of_the_rest(github, sending):
    for name in ("node_modules/left/pad.js", "web/__pycache__/app.pyc", "env/pyvenv.cfg", "env/lib/site.py", ".DS_Store"):
        (sending.folder / name).parent.mkdir(parents = True, exist_ok = True)
        (sending.folder / name).write_text("made")
    before = project_pull.revision()
    _ends()
    # They alone are no work.
    assert project_git.state(str(sending.folder))["branch"] == "main" and project_pull.revision() == before
    (sending.folder / "app.py").write_text("print('welcome')\n")
    _ends()
    sent = _on_github(github, "diff-tree", "-r", "--no-commit-id", "--name-only", "taude/ticket-closing")
    assert [name for name in sent if name] == ["app.py"] and project_pull.revision() > before
    state = project_git.state(str(sending.folder))
    assert (len(state["made"]), state["leftOut"], state["secret"], state["large"]) == (5, 6, [".env"], [])


def _merged_there(github, branch):
    _on_github(github, "update-ref", "refs/heads/main", branch)
    github.pulls[max(github.pulls)].update(state = "closed", merged = True)


def test_after_a_merge_the_next_work_starts_from_where_it_all_came_together(github, sending, chosen, monkeypatch):
    monkeypatch.setattr(project_pull_auto, "_ROUND_SECONDS", 0.0)
    chosen["openPulls"] = "ready"
    (sending.folder / "app.py").write_text("print('welcome')\n")
    _ends()
    # Still open: it goes on where it is.
    project_pull_auto._all_come_home()
    assert project_git.state(str(sending.folder))["branch"] == "taude/ticket-closing"
    _merged_there(github, "taude/ticket-closing")
    # Something is not saved yet, so it stays.
    (sending.folder / "app.py").write_text("print('bye')\n")
    project_pull_auto._all_come_home()
    assert project_git.state(str(sending.folder))["branch"] == "taude/ticket-closing"
    (sending.folder / "app.py").write_text("print('welcome')\n")
    project_pull_auto._all_come_home()
    state = project_git.state(str(sending.folder))
    assert (state["branch"], state["behind"], state["ahead"]) == ("main", 0, 0)
    assert (sending.folder / "app.py").read_text() == "print('welcome')\n"
    # The same chat goes on, with a branch and a pull request of their own.
    (sending.folder / "menu.txt").write_text("bread\n")
    _ends()
    assert github.pulls[max(github.pulls)]["head"]["ref"] == "taude/ticket-closing-2" and len(github.pulls) == 2


def test_nothing_is_sent_from_where_nobody_asked_for_it(github, sending, monkeypatch):
    before = _on_github(github, "for-each-ref")
    (sending.folder / "app.py").write_text("print('welcome')\n")
    studio_db.update_chat_project("p", {"sendsWork": False})
    _ends()
    studio_db.update_chat_project("p", {"sendsWork": True})
    # Another chat is still at work in the same folder.
    monkeypatch.setattr(git_routes, "_replying", lambda project: ["t1", "t2"])
    _ends()
    monkeypatch.setattr(git_routes, "_replying", lambda project: ["t1"])
    subprocess.run(["git", "remote", "set-url", "origin", "https://example.com/ada/shop"], cwd = sending.folder, check = True)
    _ends()
    assert _on_github(github, "for-each-ref") == before
    assert project_git.state(str(sending.folder))["branch"] == "main"


def test_what_the_model_saved_on_main_goes_to_the_branch_too(github, sending, chosen):
    chosen["openPulls"] = "ready"
    (sending.folder / "app.py").write_text("print('welcome')\n")
    ask(sending.folder, "commit", text = "Say welcome")
    subprocess.run(["git", "branch", "taude/ticket-closing"], cwd = sending.folder, check = True)
    _ends()
    assert _on_github(github, "log", "-1", "--format=%s", "taude/ticket-closing-2")[0] == "Say welcome"
    # And a pull request opens from it, when Settings says so.
    assert github.pulls[1]["head"]["ref"] == "taude/ticket-closing-2" and sending.read == []
