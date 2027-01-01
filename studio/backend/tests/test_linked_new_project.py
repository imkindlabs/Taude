# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A phone starts a project: it says a name, and this computer decides everything else."""

from __future__ import annotations

import os
import shutil
from pathlib import Path

import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from core import github_account, new_project
from core.linked_devices import access, overview
from routes import linked_devices as routes
from utils import project_workspace_settings as places

from .test_github_tool import TOKEN, folder, github, shown_as_github  # noqa: F401  (fixtures)
from .test_github_tool import ask as work


@pytest.fixture(autouse = True)
def person(tmp_path, monkeypatch):
    home = tmp_path / "ada"
    home.mkdir()
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "taude"))
    monkeypatch.setenv("UNSLOTH_STUDIO_DOCUMENTS_HOME", str(home / "Documents"))
    monkeypatch.delenv("UNSLOTH_STUDIO_PROJECTS_HOME", raising = False)
    monkeypatch.setattr(Path, "home", lambda: home)
    return home


def ask(name):
    return routes.new_project(routes.NewProject(name = name), {})


def test_a_name_is_all_it_takes(person):
    made = ask("  Flower   shop ")
    folder = person / "Taude" / "Flower-shop"
    assert made["name"] == "Flower shop" and Path(made["folder"]) == folder.resolve()
    assert [p.name for p in folder.iterdir()] == ([".git"] if shutil.which("git") else [])
    (listed,) = overview.home(overview.RunWatch())["projects"]
    assert listed["id"] == made["id"] and listed["code"] is True
    assert listed["branch"] == ("main" if shutil.which("git") else None)


def test_a_folder_that_is_there_is_never_taken(person):
    old = person / "Taude" / "shop"
    old.mkdir(parents = True)
    (old / "mine.txt").write_text("years of work")
    assert Path(ask("shop")["folder"]).name == "shop-2"
    assert Path(ask("shop")["folder"]).name == "shop-3"
    assert os.listdir(old) == ["mine.txt"]


def test_the_place_somebody_chose_in_settings_wins(person, monkeypatch):
    chosen = person / "Code"
    chosen.mkdir()
    monkeypatch.setattr(places, "get_projects_home_status", lambda: {"projects_home": str(chosen), "is_custom": True})
    monkeypatch.setattr(places, "owner_project_workspaces_roots", lambda: (chosen,))
    assert Path(ask("shop")["folder"]).parent == chosen.resolve()


@pytest.mark.parametrize(
    ("name", "folder"),
    [
        ("My shop!", "My-shop!"),
        ("../../Windows", "Windows"),
        ("C:\\Users\\ada", "C-Users-ada"),
        ("..", "project"),
        ("nul", "project"),
        ("COM1.txt", "project"),
        (".ssh", "ssh"),
        ("Blumenladen für Ömer", "Blumenladen-für-Ömer"),
        ("花店", "花店"),
        ("a\x00b", "a-b"),
        ("x" * 80, "x" * 48),
    ],
)
def test_no_name_leads_out_of_the_place(person, name, folder):
    assert new_project.folder_name(name) == folder
    assert Path(ask(name)["folder"]) == (person / "Taude" / folder).resolve()


def test_an_empty_name_is_refused(person):
    with pytest.raises(HTTPException) as no:
        ask("   ")
    assert no.value.status_code == 409 and not (person / "Taude").exists()
    with pytest.raises(ValidationError):
        routes.NewProject(name = "shop", folder = "C:/Windows")


def test_nothing_stays_behind_when_it_fails(person, monkeypatch):
    from storage import studio_db

    monkeypatch.setattr(studio_db, "upsert_chat_project", lambda *_a, **_k: (_ for _ in ()).throw(RuntimeError("full")))
    with pytest.raises(RuntimeError):
        ask("shop")
    assert os.listdir(person / "Taude") == []


def test_only_a_phone_with_every_right_may():
    asked = ("POST", "/api/linked/projects")
    assert [access.may(level, *asked) for level in access.LEVELS] == [False, False, True]
    assert not access.may(access.FULL, "PUT", "/api/chat/projects/p1/working-folder")


# --- From GitHub --------------------------------------------------------------------------------


@pytest.fixture
def shop(person, github, folder, shown_as_github):  # noqa: F811
    """A repository on GitHub with one commit in it."""
    github_account.connect_token(TOKEN)
    work(folder, "create_repository", repository = "shop")
    work(folder, "commit", text = "First")
    work(folder, "push", repository = "ada/shop", branch = "main")
    return github


def copied(repository, **more):
    return routes.copy_project(routes.CopiedProject(repository = repository, **more), {})


def test_a_repository_is_copied_into_a_new_folder(person, shop):
    assert [one["name"] for one in routes.github_repositories("SHO", {})["repositories"]] == ["ada/shop"]
    made = copied("ada/shop", sendsWork = True)
    assert Path(made["folder"]) == (person / "Taude" / "shop").resolve()
    assert (person / "Taude" / "shop" / "app.py").is_file()
    (listed,) = overview.home(overview.RunWatch())["projects"]
    assert (listed["name"], listed["branch"], listed["sends"]) == ("shop", "main", True)
    assert routes.change_project(made["id"], routes.ProjectHabits(sendsWork = False), {})["sendsWork"] is False
    assert overview.home(overview.RunWatch())["projects"][0]["sends"] is False
    # The same one again stands beside it: work may be going on in the first.
    second = copied("ada/shop")
    assert (Path(second["folder"]).name, second["name"]) == ("shop-2", "shop 2")


@pytest.mark.parametrize("name", ["ada/gone", "ada/..", "shop", "https://example.com/x", "ada/shop/../../etc", "--upload-pack=x/y"])
def test_what_can_not_be_copied_leaves_nothing_behind(person, shop, name):
    with pytest.raises(HTTPException) as no:
        copied(name)
    assert no.value.status_code == 409 and no.value.detail["message"]
    assert not any((person / "Taude").glob("*"))
    assert overview.home(overview.RunWatch())["projects"] == []


def test_a_phone_signs_in_with_a_code_but_never_changes_the_account(person, github, monkeypatch):  # noqa: F811
    monkeypatch.setenv(github_account.CLIENT_ID_ENV, "Iv1.test")
    answers = [
        {"device_code": "d", "user_code": "ABCD-1234", "interval": 0},
        {"error": "authorization_pending"},
        {"access_token": TOKEN},
    ]
    monkeypatch.setattr(github_account, "_sign_in_step", lambda path, data: answers.pop(0))
    begun = routes.github_code({})
    assert (begun["code"], begun["url"]) == ("ABCD-1234", "https://github.com/login/device")
    assert routes.github({})["login"] is None and routes.github({})["code"] is True
    said = []
    for _ in range(2):
        github_account._flow["next"] = 0
        said.append(routes.github_code_state(begun["id"], {}))
    assert said[0]["pending"] is True and said[1] == {"pending": False, "wait": None, "login": "ada"}
    assert TOKEN not in str(said) + str(routes.github({}))
    with pytest.raises(HTTPException) as no:
        routes.github_code({})
    assert no.value.detail["message"] == "GitHub is already connected."


def test_only_a_phone_with_every_right_gets_near_github():
    for method, path in [
        ("GET", "/api/linked/github"),
        ("GET", "/api/linked/github/repositories"),
        ("POST", "/api/linked/github/code"),
        ("POST", "/api/linked/github/code/x_-1"),
        ("POST", "/api/linked/projects/copy"),
        ("PATCH", "/api/linked/projects/p1"),
    ]:
        assert access.needed_level(method, path) == access.FULL
    # Signing out or handing in a token is not for the link at all, nor are the window's own addresses.
    for method, path in [
        ("DELETE", "/api/linked/github"),
        ("POST", "/api/linked/github/token"),
        ("GET", "/api/github"),
        ("POST", "/api/github/token"),
        ("POST", "/api/github/clone"),
        ("PATCH", "/api/chat/projects/p1"),
    ]:
        assert access.needed_level(method, path) is None
    with pytest.raises(ValidationError):
        routes.ProjectHabits(sendsWork = True, workingFolder = "C:/")
