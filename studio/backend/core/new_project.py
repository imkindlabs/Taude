# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""A coding project that starts in a new folder: an empty one that keeps its history from the first minute, or a copy
of one of the person's repositories on GitHub.

Whoever asks gives a name and nothing else. Where the folder goes is this computer's own choice, so a phone
can start a project here without ever pointing at one of its folders."""

from __future__ import annotations

import logging
import os
import re
import time
import uuid
from pathlib import Path
from typing import Callable

logger = logging.getLogger(__name__)

# Windows keeps these for itself, with any ending.
_TAKEN = re.compile(r"(con|prn|aux|nul|com[0-9]|lpt[0-9])(\..*)?", re.IGNORECASE)


class NotMade(Exception):
    """Said to the person as it is."""


def folder_name(name: str) -> str:
    """The name as every system can write it. Letters of every language stay."""
    plain = re.sub(r"[\x00-\x1f\x7f<>:\"/\\|?*\s]+", "-", name.strip())
    plain = re.sub(r"-{2,}", "-", plain).strip(".-_ ")[:48].rstrip(".-_ ")
    return "project" if not plain or _TAKEN.fullmatch(plain) else plain


def _place() -> Path:
    from utils.brand import BRAND_NAME
    from utils.project_workspace_settings import get_projects_home_status

    status = get_projects_home_status()
    if status["is_custom"]:
        return Path(status["projects_home"])
    # Not in Documents: a cloud often keeps that in step, and gets in the way of git and of thousands of small files.
    return Path.home() / BRAND_NAME


def _new_folder(name: str) -> tuple[str, int]:
    """The folder, and which one of this name it is."""
    place = _place()
    place.mkdir(parents = True, exist_ok = True)
    for again in range(1, 100):
        folder = place / (name if again == 1 else f"{name}-{again}")
        try:
            folder.mkdir()
        except FileExistsError:
            # Never one that is there already: it may hold somebody's work.
            continue
        return str(folder), again
    raise NotMade("There are too many folders with this name. Choose another one.")


def _begin(name: str, fill: Callable[[str], None] = lambda folder: None) -> tuple[dict, str]:
    from routes.chat_history import _checked_project_folder
    from storage import studio_db

    try:
        folder, again = _new_folder(folder_name(name))
    except OSError as no:
        logger.warning("new_project.folder_failed", exc_info = True)
        raise NotMade(f"The computer can't make a folder in {_place()}.") from no
    try:
        fill(folder)
        now = int(time.time() * 1000)
        project = studio_db.upsert_chat_project(
            {"id": str(uuid.uuid4()), "name": name if again == 1 else f"{name} {again}", "createdAt": now, "updatedAt": now},
            working_folder = _checked_project_folder(os.path.realpath(folder)),
        )
    except BaseException:
        # Only an empty one goes, and only the one that was made here.
        try:
            os.rmdir(folder)
        except OSError:
            pass
        raise
    return project, folder


def make(name: str) -> dict:
    from core import project_git

    name = " ".join(name.split())
    if not name:
        raise NotMade("Give it a name.")
    project, folder = _begin(name)
    try:
        project_git.init(folder)
    except project_git.GitRefused:
        # Without git the project works too. Its Changes page says how to turn history on.
        logger.info("new_project.no_history")
    return project


def copy(repository: str, sends_work: bool = False) -> dict:
    """The copy is a full one, so work goes on in it like in any other."""
    from core import github_account, project_git
    from core.inference.github_tool import _said
    from storage import studio_db

    name = repository.partition("/")[2]
    if not github_account.FULL_NAME.match(repository) or not name.strip("."):
        raise NotMade("Choose a repository first.")
    try:
        project, _ = _begin(name, lambda folder: project_git.clone(f"{github_account.WEB}/{repository}.git", folder))
    except project_git.GitRefused as no:
        raise NotMade(_said(no)) from no
    return studio_db.update_chat_project(project["id"], {"sendsWork": sends_work}) or project
