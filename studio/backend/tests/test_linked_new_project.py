# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""A phone starts a project: it says a name, and this computer decides everything else."""

from __future__ import annotations

import os
import shutil
from pathlib import Path

import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from core import new_project
from core.linked_devices import access, overview
from routes import linked_devices as routes
from utils import project_workspace_settings as places


@pytest.fixture(autouse = True)
def person(tmp_path, monkeypatch):
    home = tmp_path / "ada"
    home.mkdir()
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "bleep"))
    monkeypatch.setenv("UNSLOTH_STUDIO_DOCUMENTS_HOME", str(home / "Documents"))
    monkeypatch.delenv("UNSLOTH_STUDIO_PROJECTS_HOME", raising = False)
    monkeypatch.setattr(Path, "home", lambda: home)
    return home


def ask(name):
    return routes.new_project(routes.NewProject(name = name), {})


def test_a_name_is_all_it_takes(person):
    made = ask("  Flower   shop ")
    folder = person / "Bleep" / "Flower-shop"
    assert made["name"] == "Flower shop" and Path(made["folder"]) == folder.resolve()
    assert [p.name for p in folder.iterdir()] == ([".git"] if shutil.which("git") else [])
    (listed,) = overview.home(overview.RunWatch())["projects"]
    assert listed["id"] == made["id"] and listed["code"] is True
    assert listed["branch"] == ("main" if shutil.which("git") else None)


def test_a_folder_that_is_there_is_never_taken(person):
    old = person / "Bleep" / "shop"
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
    assert Path(ask(name)["folder"]) == (person / "Bleep" / folder).resolve()


def test_an_empty_name_is_refused(person):
    with pytest.raises(HTTPException) as no:
        ask("   ")
    assert no.value.status_code == 409 and not (person / "Bleep").exists()
    with pytest.raises(ValidationError):
        routes.NewProject(name = "shop", folder = "C:/Windows")


def test_nothing_stays_behind_when_it_fails(person, monkeypatch):
    from storage import studio_db

    monkeypatch.setattr(studio_db, "upsert_chat_project", lambda *_a, **_k: (_ for _ in ()).throw(RuntimeError("full")))
    with pytest.raises(RuntimeError):
        ask("shop")
    assert os.listdir(person / "Bleep") == []


def test_only_a_phone_with_every_right_may():
    asked = ("POST", "/api/linked/projects")
    assert [access.may(level, *asked) for level in access.LEVELS] == [False, False, True]
    assert not access.may(access.FULL, "PUT", "/api/chat/projects/p1/working-folder")
