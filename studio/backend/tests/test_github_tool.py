# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import json
import subprocess
from pathlib import Path

import httpx
import pytest

from core import github_account, project_git, project_pull
from core.inference import github_tool, tools
from state import tool_policy
from storage import credential_secrets
from utils.account_context import OWNER, AccountContext, as_api_caller, run_as
from utils.folder_lock import PLAN_ONLY_REFUSAL, plan_only

TOKEN = "ghp_" + "a" * 36


class PretendGitHub:
    """Answers like api.github.com, and keeps its repositories as real ones on disk."""

    def __init__(self, home):
        self.home, self.repos, self.pulls, self.seen, self.open = home, {}, {}, [], True
        self.runs, self.told, self.log = [], [], ""

    def bare(self, name):
        return self.home / f"{name.replace('/', '__')}.git"

    def __call__(self, request):
        path, method = request.url.path, request.method
        self.seen.append((method, path))
        if request.url.host == "logs.example":
            assert "authorization" not in request.headers
            return httpx.Response(200, text = self.log)
        assert request.url.host == "api.github.com"
        if not self.open or request.headers["authorization"] != f"Bearer {TOKEN}":
            return httpx.Response(401, json = {"message": "Bad credentials"})
        body = json.loads(request.content) if request.content else {}
        if path == "/user":
            return httpx.Response(200, json = {"login": "ada", "id": 7, "name": None})
        if path == "/user/repos" and method == "GET":
            return httpx.Response(200, json = list(self.repos.values()))
        if path == "/user/repos":
            name = f"ada/{body['name']}"
            if name in self.repos:
                error = {"message": "Repository creation failed.", "errors": [{"message": "name already exists"}]}
                return httpx.Response(422, json = error)
            subprocess.run(["git", "init", "-q", "--bare", "-b", "main", str(self.bare(name))], check = True)
            self.repos[name] = {
                "full_name": name,
                "html_url": f"https://github.com/{name}",
                "private": body["private"],
                "description": body["description"],
                "default_branch": "main",
            }
            return httpx.Response(201, json = self.repos[name])
        name = "/".join(path.split("/")[2:4])
        if name not in self.repos:
            return httpx.Response(404, json = {"message": "Not Found"})
        rest = path.split("/")[4:]
        if not rest:
            return httpx.Response(200, json = self.repos[name])
        if rest == ["pulls"] and method == "GET":
            wanted = request.url.params["head"].partition(":")[2]
            found = [pull for pull in self.pulls.values() if pull["head"]["ref"] == wanted]
            return httpx.Response(200, json = found[-1:])
        if rest == ["pulls"] and method == "POST":
            sha = subprocess.run(
                ["git", "-C", str(self.bare(name)), "rev-parse", body["head"]],
                capture_output = True,
                text = True,
            ).stdout.strip()
            pull = {
                "number": len(self.pulls) + 1,
                "title": body["title"],
                "html_url": f"https://github.com/{name}/pull/{len(self.pulls) + 1}",
                "head": {"ref": body["head"], "sha": sha},
                "base": {"ref": body["base"]},
                "merged": False,
                "mergeable": True,
                "state": "open",
                "draft": body.get("draft", False),
                "additions": 3,
                "deletions": 1,
                "user": {"login": "ada"},
            }
            self.pulls[pull["number"]] = pull
            return httpx.Response(201, json = pull)
        if rest[0] == "issues" and rest[2:] == ["comments"]:
            return httpx.Response(200, json = [])
        if rest[:2] == ["actions", "jobs"]:
            return httpx.Response(302, headers = {"location": "https://logs.example/9"})
        if rest[0] == "commits" and rest[2:] == ["check-runs"]:
            return httpx.Response(200, json = {"check_runs": self.runs})
        if rest[0] == "commits" and rest[2:] == ["status"]:
            return httpx.Response(200, json = {"state": "pending", "statuses": self.told})
        pull = self.pulls.get(int(rest[1])) if rest[0] == "pulls" and len(rest) > 1 else None
        if pull and rest[2:] == ["merge"]:
            if body["sha"] != pull["head"]["sha"]:
                return httpx.Response(409, json = {"message": "Head branch was modified"})
            pull["merged"] = True
            return httpx.Response(200, json = {"merged": True})
        if pull:
            return httpx.Response(200, json = pull)
        return httpx.Response(404, json = {"message": "Not Found"})


@pytest.fixture
def github(tmp_path, monkeypatch):
    for key in ("HOME", "USERPROFILE", "XDG_CONFIG_HOME"):
        monkeypatch.setenv(key, str(tmp_path))
    home = tmp_path / "github"
    home.mkdir()
    fake = PretendGitHub(home)
    client = httpx.Client
    monkeypatch.setattr(
        github_account.httpx, "Client", lambda **kw: client(transport = httpx.MockTransport(fake), **kw)
    )
    saved = {}
    monkeypatch.setattr(credential_secrets, "get_secret", lambda kind, scope: saved.get((kind, scope)))
    monkeypatch.setattr(credential_secrets, "upsert_secret", lambda kind, scope, v: saved.update({(kind, scope): v}))
    monkeypatch.setattr(credential_secrets, "delete_secret", lambda kind, scope: saved.pop((kind, scope), None))
    monkeypatch.setattr(project_git, "PROTOCOLS", "https:ssh:file")
    fake.saved = saved
    # The repositories live on disk, so github.com addresses are read from there.
    rewrites = f'[url "{home.as_posix()}/ada__"]\n\tinsteadOf = https://github.com/ada/\n'
    (tmp_path / ".gitconfig").write_text(rewrites)
    return fake


@pytest.fixture
def folder(tmp_path):
    work = tmp_path / "work"
    work.mkdir()
    (work / "app.py").write_text("print('hi')\n")
    (work / ".env").write_text("KEY=1\n")
    return work


def ask(folder, action, **arguments):
    return github_tool.run({"action": action, **arguments}, str(folder))


@pytest.fixture
def shown_as_github(monkeypatch):
    """`git remote get-url` shows the rewritten address here; on a real machine it is github.com's."""
    real = project_git._shown_url

    def shown(url):
        text = real(url)
        return f"github.com/ada/{text.rpartition('/ada__')[2]}" if "/ada__" in text else text

    monkeypatch.setattr(project_git, "_shown_url", shown)


def test_a_new_folder_becomes_a_merged_pull_request(github, folder, shown_as_github):
    github_account.connect_token(TOKEN)
    assert "not a git repository" in ask(folder, "status")
    assert "private repository ada/shop" in ask(folder, "create_repository", repository = "shop")
    assert github.repos["ada/shop"]["private"] is True
    assert "Error" in ask(folder, "commit")
    assert "left out" in ask(folder, "commit", text = "First")
    said = ask(folder, "push", repository = "ada/shop", branch = "main")
    assert said == "Pushed 1 commits to main on ada/shop."
    listed = ["git", "-C", str(github.bare("ada/shop")), "ls-tree", "--name-only", "main"]
    assert subprocess.run(listed, capture_output = True, text = True).stdout.split() == ["app.py"]
    author = subprocess.run([*listed[:3], "log", "-1", "--format=%ae", "main"], capture_output = True, text = True)
    assert author.stdout.strip() == "7+ada@users.noreply.github.com"

    assert "Created better" in ask(folder, "create_branch", branch = "better")
    (folder / "app.py").write_text("print('hello')\n")
    assert "modified: app.py" in ask(folder, "status")
    ask(folder, "commit", text = "Say hello")
    ask(folder, "push", repository = "ada/shop", branch = "better")
    assert "#1, better into main" in ask(folder, "open_pull_request", title = "Say hello")
    assert ask(folder, "merge_pull_request", repository = "ada/shop", number = 1) == "Merged #1 into main on ada/shop."
    assert ask(folder, "switch_branch", branch = "main") == "Switched to main."


def test_a_push_goes_only_where_the_card_said(github, folder, shown_as_github):
    github_account.connect_token(TOKEN)
    ask(folder, "create_repository", repository = "shop")
    ask(folder, "commit", text = "First")
    assert "Which repository" in ask(folder, "push", branch = "main")
    assert "Which branch" in ask(folder, "push", repository = "ada/shop")
    assert "linked to ada/shop, not ada/other" in ask(folder, "push", repository = "ada/other", branch = "main")
    assert "current branch is main" in ask(folder, "push", repository = "ada/shop", branch = "other")
    subprocess.run(["git", "remote", "set-url", "origin", "https://example.com/ada/shop"], cwd = folder, check = True)
    assert "no GitHub repository" in ask(folder, "push", repository = "ada/shop", branch = "main")


def test_a_linked_folder_is_not_linked_again(github, folder, shown_as_github):
    github_account.connect_token(TOKEN)
    ask(folder, "create_repository", repository = "shop")
    assert "already linked" in ask(folder, "create_repository", repository = "second")
    assert "name already exists" in ask(folder, "create_repository", repository = "shop")


@pytest.mark.parametrize("action", [*github_tool.READS, *github_tool.CHANGES, "delete_repository", None, 3])
def test_only_reads_go_through_without_asking(action):
    asks = action not in github_tool.READS
    call = {"action": action}
    for mode in ("auto", "off"):
        assert (
            tool_policy.needs_tool_confirmation(
                confirm_tool_calls = True,
                bypass_permissions = False,
                permission_mode = mode,
                name = "github",
                arguments = call,
            )
            is asks
        )
    ran = plan_only(lambda name, arguments: "ran")("github", call)
    assert ran == (PLAN_ONLY_REFUSAL if asks else "ran")


def test_before_connecting_a_model_can_only_ask_for_it(github, folder, monkeypatch):
    monkeypatch.setattr(tools, "session_runs_in_user_folder", lambda session: True)
    offered = github_tool.schema("s")
    assert offered is github_tool.CONNECT_SCHEMA and offered["function"]["parameters"]["properties"] == {}
    assert not github_tool.changes_something({})
    for call in ({}, {"action": "create_repository", "repository": "ada/shop"}):
        assert github_tool.run(call, str(folder)) == github_tool.CONNECT_FIRST
    assert github.seen == []
    github_account.connect_token(TOKEN)
    # Connected in between: a call without an action still does nothing, and one with an action asks as always.
    assert github_tool.run({}, str(folder)).startswith("Error")
    assert all(github_tool.changes_something({"action": action}) for action in (None, 7, "", "push"))


def test_the_sign_in_is_the_owners_and_stays_here(github, monkeypatch):
    status = github_account.connect_token(TOKEN)
    assert status["login"] == "ada" and TOKEN not in json.dumps(status)
    monkeypatch.setattr(tools, "session_runs_in_user_folder", lambda session: True)
    assert github_tool.schema("s") is github_tool.SCHEMA
    assert run_as(as_api_caller(OWNER), github_tool.schema, "s") is None
    other = AccountContext("other", "other")
    assert run_as(other, github_tool.schema, "s") is None and run_as(other, github_account.git_env) == {}
    monkeypatch.setattr(tools, "session_runs_in_user_folder", lambda session: False)
    assert github_tool.schema("s") is None
    env = github_account.git_env()
    assert env["GIT_CONFIG_KEY_0"] == "http.https://github.com/.extraheader"
    assert github_account.disconnect()["connected"] is False and github_account.git_env() == {}


def test_the_owner_can_keep_models_out(github, monkeypatch):
    monkeypatch.setattr(tools, "session_runs_in_user_folder", lambda session: True)
    assert github_account.connect_token(TOKEN)["modelsMay"] is True
    assert github_account.let_models(False)["modelsMay"] is False
    assert github_tool.schema("s") is None
    # Also for a model that calls it without having been offered it.
    assert tools.execute_tool("github", {"action": "status"}, session_id = "s").startswith("Error")
    # A new sign-in doesn't undo the choice.
    github_account.disconnect()
    assert github_account.connect_token(TOKEN)["modelsMay"] is False
    github_account.let_models(True)
    assert github_tool.schema("s") is github_tool.SCHEMA


def test_an_ended_sign_in_says_so(github, folder):
    github_account.connect_token(TOKEN)
    github.open = False
    assert "Reconnect GitHub" in ask(folder, "list_repositories")
    with pytest.raises(github_account.GitHubError, match = "rejected"):
        github_account.connect_token(TOKEN)


def test_github_cli_is_asked_and_its_token_is_not_kept(github, monkeypatch):
    calls = []

    def answer(argv, **kwargs):
        calls.append(argv[1:])
        return subprocess.CompletedProcess(argv, 0, stdout = TOKEN + "\n", stderr = "")

    monkeypatch.setattr(github_account, "cli_path", lambda: "gh")
    monkeypatch.setattr(github_account.subprocess, "run", answer)
    assert github_account.connect_cli()["source"] == "cli"
    assert calls == [["auth", "token", "--hostname", "github.com"]]
    assert TOKEN not in "".join(github.saved.values())


def test_signing_in_with_a_code(github, monkeypatch):
    now, answers = [0.0], [{"error": "authorization_pending"}, {"error": "slow_down"}, {"access_token": TOKEN}]
    monkeypatch.setattr(github_account.time, "monotonic", lambda: now[0])
    monkeypatch.setattr(github_account, "CLIENT_ID", "")
    with pytest.raises(github_account.GitHubError, match = "isn't available in this build"):
        github_account.start_code()
    monkeypatch.setenv(github_account.CLIENT_ID_ENV, "Iv1.test")

    def step(path, data):
        if path.endswith("/code"):
            return {"device_code": "secret", "user_code": "AB12-CD34", "expires_in": 900, "interval": 5}
        return answers.pop(0)

    monkeypatch.setattr(github_account, "_sign_in_step", step)
    flow = github_account.start_code()
    assert flow["code"] == "AB12-CD34" and "secret" not in json.dumps(flow)
    assert github_account.poll_code(flow["id"])["pending"] and len(answers) == 3
    for expected in (5, 10):
        now[0] += 11
        assert github_account.poll_code(flow["id"]) == {"pending": True, "wait": expected}
    now[0] += 11
    assert github_account.poll_code(flow["id"])["login"] == "ada"
    with pytest.raises(github_account.GitHubError):
        github_account.poll_code(flow["id"])


def test_a_sign_in_that_ends_is_renewed_once(github, monkeypatch):
    now, asked = [1000.0], []
    monkeypatch.setattr(github_account.time, "time", lambda: now[0])

    def step(path, data):
        asked.append(data)
        return {"access_token": f"renewed{len(asked)}", "refresh_token": f"next{len(asked)}", "expires_in": 28800}

    monkeypatch.setattr(github_account, "_sign_in_step", step)
    first = {"access_token": TOKEN, "refresh_token": "first", "expires_in": 28800}
    github_account._save("code", TOKEN, github_account._kept(first))
    assert github_account.token() == TOKEN and asked == []
    now[0] += 28800
    assert github_account.token() == "renewed1" == github_account.token()
    assert [data["refresh_token"] for data in asked] == ["first"] and "client_secret" not in asked[0]
    assert github_account.status()["login"] == "ada"

    # Offline: what is left still counts, and an ended one says why.
    def offline(path, data):
        raise github_account.GitHubError("GitHub can't be reached.")

    monkeypatch.setattr(github_account, "_sign_in_step", offline)
    now[0] += 28800 - 60
    assert github_account.token() == "renewed1"
    now[0] += 120
    with pytest.raises(github_account.GitHubError, match = "can't be reached"):
        github_account.token()
    monkeypatch.setattr(github_account, "_sign_in_step", lambda path, data: {"error": "bad_refresh_token"})
    with pytest.raises(github_account.GitHubError, match = "no longer valid"):
        github_account.token()


def test_a_sign_in_without_an_end_is_never_renewed(github, monkeypatch):
    monkeypatch.setattr(github_account, "_sign_in_step", lambda path, data: pytest.fail("asked GitHub"))
    github_account._save("code", TOKEN, github_account._kept({"access_token": TOKEN}))
    monkeypatch.setattr(github_account.time, "time", lambda: 9e12)
    assert github_account.token() == TOKEN


def test_a_copy_goes_into_a_new_folder(github, folder, tmp_path, shown_as_github):
    github_account.connect_token(TOKEN)
    ask(folder, "create_repository", repository = "shop")
    ask(folder, "commit", text = "First")
    ask(folder, "push", repository = "ada/shop", branch = "main")
    parent = tmp_path / "Taude"
    assert github_account.clone("ada/shop").replace("\\", "/") == (parent / "shop").as_posix()
    assert (parent / "shop" / "app.py").is_file()
    for name in ("ada/shop", "ada/../x", "--upload-pack=x/y", "ada", "ada/.."):
        with pytest.raises(github_account.GitHubError):
            github_account.clone(name)


# --- What a chat's work comes to ----------------------------------------------------------------


@pytest.fixture
def pulls(tmp_path, monkeypatch):
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "studio"))
    monkeypatch.setattr(project_pull, "_FRESH_SECONDS", 0.0)


@pytest.fixture
def branch(github, folder, shown_as_github, pulls):
    """A project on GitHub, with one saved step on its own branch that GitHub does not have."""
    github_account.connect_token(TOKEN)
    ask(folder, "create_repository", repository = "shop")
    ask(folder, "commit", text = "First")
    assert "Pushed" in ask(folder, "push", repository = "ada/shop", branch = "main")
    ask(folder, "create_branch", branch = "sweet-gates")
    (folder / "app.py").write_text("print('hi')\nprint('closed')\n")
    ask(folder, "commit", text = "Close tickets from the corner")
    return folder


def opened(folder, **changes):
    found = project_pull.look(str(folder), "t1", "Ticket closing")
    ready = found["ready"]
    asked = {"title": ready["title"], "text": ready["text"], "base": found["base"], "draft": False}
    asked.update({"head": found["head"], "url": ready["url"], **changes})
    with project_git.writing(str(folder)) as repo:
        return project_pull.open_one(repo, "t1", **asked)


def test_work_on_a_branch_can_become_a_pull_request(github, branch):
    found = project_pull.look(str(branch), "t1", "Ticket closing")
    assert (found["branch"], found["base"], found["added"], found["removed"]) == ("sweet-gates", "main", 1, 0)
    # One saved step speaks for itself, and GitHub does not have it yet.
    assert found["ready"]["title"] == "Close tickets from the corner"
    assert found["ready"]["sends"] is True and "pull" not in found
    made = opened(branch)
    assert (made["number"], made["state"], made["added"]) == (1, "open", 3)
    assert github.pulls[1]["head"]["sha"] == found["head"]
    again = project_pull.look(str(branch), "t1")
    assert again["pull"]["number"] == 1 and "ready" not in again
    assert project_pull.kept()["t1"]["state"] == "open"


def test_only_saved_lines_count(github, branch):
    (branch / "notes.txt").write_text("one\ntwo\n")
    found = project_pull.look(str(branch), "t1", "Ticket closing")
    # The note is still to be saved. Nobody is asked to save the private .env.
    assert (found["added"], found["removed"], found["changed"]) == (1, 0, 1)


def test_several_steps_take_the_name_of_the_chat(github, branch):
    (branch / "more.py").write_text("x = 1\n")
    ask(branch, "commit", text = "Add an undo")
    ready = project_pull.look(str(branch), "t1", "Ticket closing")["ready"]
    assert ready["title"] == "Ticket closing"
    assert ready["text"] == "- Close tickets from the corner\n- Add an undo"


def test_only_what_was_shown_is_sent(github, branch):
    with pytest.raises(project_git.GitRefused) as no:
        opened(branch, head = "0" * 40)
    assert no.value.code == "changed" and not github.pulls


def test_a_merged_one_shows_as_merged_and_new_work_can_follow(github, branch):
    made = opened(branch)
    before = project_pull.revision()
    done = project_pull.merge("ada/shop", made["number"], made["sha"], "merge")
    assert done["state"] == "merged" and project_pull.kept()["t1"]["state"] == "merged"
    assert project_pull.revision() > before
    assert "ready" not in project_pull.look(str(branch), "t1")
    (branch / "more.py").write_text("x = 1\n")
    ask(branch, "commit", text = "Add an undo")
    after = project_pull.look(str(branch), "t1")
    assert after["pull"]["state"] == "merged" and "ready" in after


@pytest.mark.parametrize(
    "runs, told, checks",
    [
        ([], [], None),
        ([("completed", "success"), ("completed", "skipped")], [], "passed"),
        ([("completed", "success"), ("in_progress", None)], [], "running"),
        ([("queued", None), ("completed", "timed_out")], [], "failed"),
        ([], ["pending"], "running"),
        ([("completed", "success")], ["error"], "failed"),
    ],
)
def test_its_checks_are_told_in_one_word(github, branch, runs, told, checks):
    github.runs = [{"status": status, "conclusion": end} for status, end in runs]
    github.told = [{"state": state} for state in told]
    opened(branch)
    assert project_pull.look(str(branch), "t1")["pull"].get("checks") == checks
    assert project_pull.public(project_pull.kept()["t1"]).get("checks") == checks


def test_the_model_reads_why_a_check_failed(github, branch):
    opened(branch)
    stamp = "2026-12-27T17:10:47.1234567Z "
    lines = [f"step {at}" for at in range(300)]
    lines += ["\x1b[31mFAILED test_cart.py\x1b[0m", "##[error]Process completed with exit code 1.", "Cleaning up"]
    github.log = "\n".join(stamp + line for line in lines)
    github.runs = [
        {"id": 9, "name": "tests", "status": "completed", "conclusion": "failure", "app": {"slug": "github-actions"}},
        {"id": 8, "name": "lint", "status": "completed", "conclusion": "failure", "output": {"title": "2 problems"}},
        {"id": 7, "name": "docs", "status": "completed", "conclusion": "success"},
    ]
    github.pulls[1].update(commits = 1, changed_files = 1, body = "")
    said = ask(branch, "view_pull_request", number = 1, repository = "ada/shop")
    assert "tests: failure" in said and "docs: success" in said and "Why docs" not in said
    assert "Why lint failed:\n2 problems" in said
    why = said.partition("Why tests failed:\n")[2]
    assert "\nFAILED test_cart.py\n##[error]Process completed" in why and stamp not in why
    assert "step 299" in why and "step 200" not in why


def test_a_conflict_shows_until_it_is_solved_or_the_work_is_over(github, branch):
    assert "conflicts" not in opened(branch)
    before = project_pull.revision()
    for can_be_merged, state, shown in ((False, "open", True), (None, "open", False), (False, "closed", False)):
        github.pulls[1].update(mergeable = can_be_merged, state = state)
        assert project_pull.look(str(branch), "t1")["pull"].get("conflicts", False) is shown
    assert project_pull.revision() == before + 3


def test_pull_requests_kept_by_an_older_version_stay(pulls, tmp_path):
    (tmp_path / "studio").mkdir(exist_ok = True)
    conn = project_pull._connect()
    conn.executescript(
        "ALTER TABLE chat_pull_requests DROP COLUMN conflicts; ALTER TABLE chat_pull_requests DROP COLUMN checks;"
        "INSERT INTO chat_pull_requests VALUES ('t1','ada/shop',7,'Old','open','u',NULL,NULL,NULL,1,2,0);"
    )
    conn.close()
    project_pull._ready.clear()
    assert project_pull.public(project_pull.kept()["t1"]) == {
        "repository": "ada/shop", "number": 7, "title": "Old", "state": "open", "url": "u", "added": 1, "removed": 2,
    }


def test_a_pull_request_opened_elsewhere_is_found_by_its_branch(github, branch):
    assert "Pushed" in ask(branch, "push", repository = "ada/shop", branch = "sweet-gates")
    assert "Opened pull request #1" in ask(branch, "open_pull_request", title = "From the desktop")
    assert project_pull.look(str(branch), "t2")["pull"]["title"] == "From the desktop"


@pytest.mark.parametrize(
    "prepare, why",
    [
        (lambda folder: ask(folder, "switch_branch", branch = "main"), "main"),
        (lambda folder: github_account.disconnect(), "not_connected"),
        (lambda folder: subprocess.run(["git", "-C", str(folder), "remote", "remove", "origin"], check = True), "no_github"),
        (lambda folder: ask(folder, "switch_branch", branch = "main") and ask(folder, "create_branch", branch = "empty"), "nothing_saved"),
    ],
)
def test_it_says_why_there_is_no_button(github, branch, prepare, why):
    prepare(branch)
    found = project_pull.look(str(branch), "t1")
    assert found.get("why") == why and "ready" not in found


def test_a_folder_without_git_has_nothing_to_send(github, folder, pulls):
    assert project_pull.look(str(folder), "t1") == {"repo": False}


def test_the_window_hears_of_pull_requests(github, branch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from auth.authentication import get_current_subject
    from routes import chat_history

    app = FastAPI()
    app.include_router(chat_history.router, prefix = "/api/chat")
    app.dependency_overrides[get_current_subject] = lambda: "test-user"
    client = TestClient(app)
    assert client.get("/api/chat/pulls").json() == {}
    count = client.get("/api/chat/revision").json()["pulls"]
    made = opened(branch)
    assert client.get("/api/chat/revision").json()["pulls"] > count
    told = client.get("/api/chat/pulls").json()["t1"]
    assert (told["number"], told["state"], told["added"]) == (made["number"], "open", 3)
    assert "looked_at" not in told


# --- Settings > Code ----------------------------------------------------------------------------


def choose(**changes):
    from utils.device_sync_settings import update_client_preferences

    update_client_preferences({"chat": changes})


def test_a_model_s_branch_gets_the_prefix(github, branch):
    assert "Created fix-login" in ask(branch, "create_branch", branch = "fix-login")
    choose(branchPrefix = "taude")
    assert "Created taude/fix-prices" in ask(branch, "create_branch", branch = "fix-prices")
    # A name that has a first part of its own stays as it was asked for.
    assert "Created docs/readme" in ask(branch, "create_branch", branch = "docs/readme")


def test_a_separate_copy_goes_where_the_setting_says(github, branch):
    with project_git.writing(str(branch)) as repo:
        beside = Path(project_git.add_worktree(repo, "one")["path"])
    assert beside.parent == branch.parent / f"{branch.name}-worktrees"
    choose(separateCopies = "inside")
    before = project_git.state(str(branch))["changed"]
    with project_git.writing(str(branch)) as repo:
        inside = [Path(project_git.add_worktree(repo, name)["path"]) for name in ("two", "three")]
    assert [path.parent for path in inside] == [branch / ".taude" / "worktrees"] * 2
    assert project_git.state(str(branch))["changed"] == before, "the copies must not show up as changes"
    assert project_git.state(str(inside[0]))["branch"] == "two"
    for left, path in ((True, inside[0]), (False, inside[1])):
        with project_git.writing(str(path)) as repo:
            project_git.remove_worktree(repo)
        assert not path.exists() and (branch / ".taude").exists() == left
