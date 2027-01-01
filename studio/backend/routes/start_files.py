# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The start file of a connection: which script starts its server, and whether that server is up."""

from __future__ import annotations

import asyncio
from typing import Optional

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel

from auth import policy
from auth.authentication import authenticated_via_api_key, get_current_subject
from core.inference import start_file
from routes.provider_credentials import require_ui_session
from storage import providers_db


async def _owner_in_the_app(
    current_subject: str = Depends(get_current_subject),
    via_api_key: bool = Depends(authenticated_via_api_key),
) -> None:
    require_ui_session(via_api_key)
    await policy.require_owner()


router = APIRouter(dependencies = [Depends(_owner_in_the_app)])


class StartFileStatus(BaseModel):
    path: str
    on_open: bool
    state: str
    detail: Optional[str] = None


class StartFileChoice(BaseModel):
    # Only the desktop dialog can sign one, so neither a web page nor a model can name a file to run.
    native_path_lease: Optional[str] = None
    on_open: Optional[bool] = None


def _connection(provider_id: str) -> dict:
    row = providers_db.get_own_provider(provider_id)
    if row is None:
        raise HTTPException(status_code = 404, detail = "Connection not found")
    return row


async def _status(provider_id: str) -> StartFileStatus:
    entry = (await asyncio.to_thread(start_file.statuses)).get(provider_id)
    if entry is None:
        raise HTTPException(status_code = 404, detail = "This connection has no start script.")
    return StartFileStatus(**entry)


@router.get("", response_model = dict[str, StartFileStatus])
async def list_start_files():
    return await asyncio.to_thread(start_file.statuses)


@router.put("/{provider_id}", response_model = StartFileStatus)
async def set_start_file(provider_id: str, payload: StartFileChoice):
    from utils.native_path_leases import NativePathLeaseError, verify_native_path_lease

    row = _connection(provider_id)
    try:
        if payload.native_path_lease is not None:
            if not start_file.on_this_computer(row["base_url"]):
                raise start_file.StartFileError(
                    "Start scripts are only available for servers on this computer."
                )
            grant = verify_native_path_lease(
                payload.native_path_lease,
                operation = "start-server",
                expected_kind = "start-file",
                expected_path_type = "file",
            )
            await asyncio.to_thread(
                start_file.choose,
                provider_id,
                str(grant.canonical_path),
                on_open = payload.on_open is not False,
            )
        elif payload.on_open is not None:
            await asyncio.to_thread(start_file.set_on_open, provider_id, payload.on_open)
    except (NativePathLeaseError, start_file.StartFileError) as exc:
        raise HTTPException(status_code = 400, detail = str(exc)) from exc
    return await _status(provider_id)


@router.delete("/{provider_id}", status_code = 204)
async def clear_start_file(provider_id: str):
    await start_file.forget(provider_id)


@router.post("/{provider_id}/start", response_model = StartFileStatus)
async def start_server(provider_id: str):
    await start_file.start(_connection(provider_id))
    return await _status(provider_id)


@router.post("/{provider_id}/stop", response_model = StartFileStatus)
async def stop_server(provider_id: str):
    await start_file.stop(provider_id)
    return await _status(provider_id)
