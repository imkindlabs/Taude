# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Connecting the owner's GitHub account, and the repositories it can open."""

from __future__ import annotations

import time
import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, ConfigDict, Field

from auth import policy
from auth.authentication import authenticated_via_api_key, get_current_subject
from core import github_account
from core.github_account import GitHubError
from core.project_git import GitRefused
from routes.provider_credentials import require_ui_session


async def _owner_in_the_app(
    current_subject: str = Depends(get_current_subject),
    via_api_key: bool = Depends(authenticated_via_api_key),
) -> None:
    require_ui_session(via_api_key)
    await policy.require_owner()


router = APIRouter(dependencies = [Depends(_owner_in_the_app)])


class _Body(BaseModel):
    model_config = ConfigDict(extra = "forbid")


class TokenRequest(_Body):
    token: Annotated[str, Field(min_length = 1, max_length = 500, repr = False)]


class ModelsRequest(_Body):
    modelsMay: bool


class CloneRequest(_Body):
    repository: Annotated[str, Field(min_length = 3, max_length = 200)]


def _answer(work, *args):
    try:
        return work(*args)
    except GitHubError as exc:
        # Never 401: the interface takes that as its own sign-in having ended.
        raise HTTPException(status_code = 404 if exc.status == 404 else 409, detail = str(exc)) from exc
    except GitRefused as exc:
        from core.inference.github_tool import _said
        raise HTTPException(status_code = 409, detail = _said(exc)) from exc


@router.get("")
def get_status():
    return github_account.status()


@router.patch("")
def let_models(body: ModelsRequest):
    return github_account.let_models(body.modelsMay)


@router.post("/cli")
def connect_cli():
    return _answer(github_account.connect_cli)


@router.post("/token")
def connect_token(body: TokenRequest):
    return _answer(github_account.connect_token, body.token)


@router.post("/code")
def start_code():
    return _answer(github_account.start_code)


@router.post("/code/{flow_id}")
def poll_code(flow_id: str):
    return _answer(github_account.poll_code, flow_id)


@router.delete("")
def disconnect():
    return github_account.disconnect()


@router.get("/repositories")
def repositories(q: str = Query("", max_length = 200)):
    return {"repositories": _answer(github_account.repositories, q)}


@router.post("/clone")
def clone(body: CloneRequest):
    """Copies the repository and opens the copy as a project."""
    from routes.chat_history import ChatProjectCreate, _checked_project_folder
    from storage.studio_db import upsert_chat_project

    folder = _checked_project_folder(_answer(github_account.clone, body.repository))
    now = int(time.time() * 1000)
    project = ChatProjectCreate(
        id = str(uuid.uuid4()), name = body.repository.partition("/")[2], createdAt = now, updatedAt = now
    )
    upsert_chat_project(
        project.model_dump(exclude = {"nativePathLease", "reuseExisting"}), working_folder = folder
    )
    return {"path": folder[0], "projectId": project.id}
