# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Two sides of linked devices. ``owner_router`` is this computer's settings page: turn the line on,
show a code, list and remove devices. ``device_router`` is what a linked device itself uses; it answers
only requests that came through the gate."""

from __future__ import annotations

import asyncio
import base64
import json
import re
from typing import Annotated, Any, Literal, Optional, Union

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, ConfigDict, Field, StrictBool

from auth.authentication import authenticated_via_api_key, get_current_subject
from core import project_pull
from core.linked_devices import access, clipboard, efforts, gate, images, link, machine, overview, pairing, private, queue, rewind, servers, short, turns, view
from core.linked_devices.visits import NoSite, visits
from core.linked_devices.gate import DEVICE_STATE
from loggers import get_logger
from storage import linked_devices_db as devices
from utils.account_context import is_owner_context

logger = get_logger(__name__)

Id = Annotated[str, Field(min_length = 1, max_length = 256)]
Level = Literal["watch", "chat", "full"]


class _Body(BaseModel):
    model_config = ConfigDict(extra = "forbid")


# --- This computer's side ----------------------------------------------------------------------


def _owner_at_the_computer(
    request: Request,
    current_subject: str = Depends(get_current_subject),
    via_api_key: bool = Depends(authenticated_via_api_key),
) -> str:
    """A key, another account or a linked device may not link devices or change what they can do."""
    if via_api_key or not is_owner_context() or request.scope.get("state", {}).get(DEVICE_STATE):
        raise HTTPException(status_code = 403, detail = "Devices are linked in Taude on the computer.")
    return current_subject


owner_router = APIRouter()


class SwitchRequest(_Body):
    on: Optional[StrictBool] = None
    away: Optional[StrictBool] = None
    clipboard: Optional[StrictBool] = None


class CodeRequest(_Body):
    # "all" is for another computer, which shows this one's own window.
    level: Union[Level, Literal["all"]] = "chat"


class DeviceChange(_Body):
    name: Optional[Annotated[str, Field(min_length = 1, max_length = 60)]] = None
    level: Optional[Level] = None


def _shown(device: dict) -> dict:
    return {key: value for key, value in device.items() if key != "subject"}


@owner_router.get("")
def linked_devices(request: Request, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    link.refresh_addresses(request.app)
    return {**link.status(), "devices": [_shown(d) for d in devices.list_all()]}


@owner_router.put("")
def switch(
    body: SwitchRequest, request: Request, owner: str = Depends(_owner_at_the_computer)
) -> dict:
    state = link.turn(request.app, on = body.on, away = body.away, clipboard = body.clipboard)
    logger.info(
        "linked_devices.switched subject=%s on=%s away=%s clipboard=%s",
        owner, state["on"], state["away"], state["clipboard"],
    )
    return {**state, "devices": [_shown(d) for d in devices.list_all()]}


@owner_router.post("/code")
def new_code(
    body: CodeRequest, request: Request, owner: str = Depends(_owner_at_the_computer)
) -> dict:
    if not link.saved()["on"]:
        link.turn(request.app, on = True)
    places = link.addresses()
    if not places:
        reason = link.status()["wifi"]["error"] or "no_network"
        raise HTTPException(status_code = 409, detail = reason)
    made = pairing.begin(body.level, owner)
    return {
        "code": pairing.shown_code(made.code),
        "link": pairing.link_text(made.code, [*places, *link.direct_address()], link.computer_name()),
        "addresses": places,
        "seconds": pairing.LIFETIME_SECONDS,
        "linkedBefore": link.linked_count(),
    }


@owner_router.get("/code")
def code_state(
    linked_before: Annotated[int, Query(alias = "linkedBefore", ge = 0)] = 0,
    _owner: str = Depends(_owner_at_the_computer),
) -> dict:
    """Polled while a code is on screen, so the page can say who came in."""
    return {"open": pairing.current() is not None, "linked": link.linked_since(linked_before)}


@owner_router.delete("/code", status_code = 204)
def close_code(_owner: str = Depends(_owner_at_the_computer)) -> Response:
    pairing.end()
    return Response(status_code = 204)


@owner_router.patch("/{device_id}")
def change_device(
    device_id: str, body: DeviceChange, owner: str = Depends(_owner_at_the_computer)
) -> dict:
    if not devices.update(device_id, name = body.name, level = body.level):
        raise HTTPException(status_code = 404, detail = "This device is no longer linked.")
    if body.level is not None:
        # It asks what it may do whenever it opens its live line.
        gate.cut(device_id, listening = True)
    logger.info("linked_devices.changed subject=%s level=%s", owner, body.level)
    return _shown(devices.get(device_id) or {})


async def _unlink(device_id: str, but: Optional[gate.Line] = None) -> None:
    await asyncio.to_thread(devices.remove, device_id)
    gate.cut(device_id, but = but)
    private.end_all(device_id)


@owner_router.delete("/{device_id}", status_code = 204)
async def remove_device(device_id: str, owner: str = Depends(_owner_at_the_computer)) -> Response:
    await _unlink(device_id)
    logger.info("linked_devices.removed subject=%s", owner)
    return Response(status_code = 204)


# --- The device's side -------------------------------------------------------------------------


def _this_device(
    request: Request, _subject: str = Depends(get_current_subject)
) -> dict:
    device = request.scope.get("state", {}).get(DEVICE_STATE)
    if not isinstance(device, dict):
        raise HTTPException(status_code = 404, detail = "Not Found")
    return device


device_router = APIRouter()
_NDJSON = "application/x-ndjson"
_URI_SAFE = "-_.!~*'()"


def _refuse(refused: turns.TurnRefused) -> HTTPException:
    return HTTPException(
        status_code = refused.status, detail = {"code": refused.code, "message": refused.message}
    )


def _thread(thread_id: str) -> dict:
    from storage.studio_db import get_chat_thread

    thread = get_chat_thread(thread_id)
    if thread is None:
        raise HTTPException(status_code = 404, detail = {"code": "no_chat", "message": "This chat no longer exists."})
    return thread


def _note_place(device_id: str) -> Optional[str]:
    """Where the device finds a note with this computer's address when it is no longer where it was."""
    from core.linked_devices import note
    from storage import linked_devices_db as devices

    key = devices.key_of(device_id) if link.saved()["away"] else None
    return note.place(key) if key else None


def _me(device: dict) -> dict:
    return {
        "device": {"id": device["id"], "name": device["name"], "level": device["level"]},
        **link.told_to_device(),
        "note": _note_place(device["id"]),
        "model": turns.running_model(),
    }


@device_router.get("/me")
def me(device: dict = Depends(_this_device)) -> dict:
    return _me(device)


@device_router.get("/hello")
def hello(_device: dict = Depends(_this_device)) -> dict:
    """What a linked computer asks first: is it still you, and where are you today?"""
    return {**link.told_to_device(), "platform": link.platform_name()}


class RenameRequest(_Body):
    name: Annotated[str, Field(min_length = 1, max_length = 60)]


@device_router.put("/me")
def rename_me(body: RenameRequest, device: dict = Depends(_this_device)) -> dict:
    devices.update(device["id"], name = body.name)
    return _me({**device, "name": body.name})


@device_router.delete("/me", status_code = 204)
async def unlink_me(request: Request, device: dict = Depends(_this_device)) -> Response:
    # Its own question still gets its answer.
    await _unlink(device["id"], but = request.scope["state"].get(gate.LINE_STATE))
    return Response(status_code = 204)


@device_router.get("/home")
def home(archived: bool = False, _device: dict = Depends(_this_device)) -> dict:
    return overview.home(overview.RunWatch(), archived = archived)


@device_router.get("/machine")
def machine_now(_device: dict = Depends(_this_device)) -> dict:
    return machine.reading()


# How often a quiet line says that it is still there. A phone in someone's hand asks for it often, to notice a lost
# connection soon; one in a pocket seldom, to let it sleep.
_BEAT = Query(15, ge = 3, le = 30)


@device_router.get("/live")
async def live(beat: int = _BEAT, device: dict = Depends(_this_device)) -> StreamingResponse:
    shares = access.may(device["level"], "GET", "/api/linked/clipboard") and clipboard.available()
    return StreamingResponse(overview.follow_home(device["id"], beat, clipboard = shares), media_type = _NDJSON)


def _shared() -> None:
    if not link.saved()["clipboard"]:
        raise HTTPException(
            status_code = 403,
            detail = {"code": "clipboard_off", "message": "Clipboard sharing is off on this computer."},
        )


def _clipboard_busy() -> HTTPException:
    return HTTPException(
        status_code = 503,
        detail = {"code": "clipboard_busy", "message": "The clipboard is in use by another app. Try again."},
    )


@device_router.get("/clipboard")
def read_clipboard(_device: dict = Depends(_this_device)) -> dict:
    _shared()
    try:
        mark, clip = clipboard.mark(), clipboard.read()
    except clipboard.Busy:
        raise _clipboard_busy() from None
    if clip.text is not None and len(clip.text) > clipboard.MOST_LETTERS:
        raise HTTPException(status_code = 413, detail = {"code": "too_long", "message": "The copied text is too long."})
    return {"text": clip.text, "private": clip.private, "mark": mark}


class ClipboardText(_Body):
    text: Annotated[str, Field(min_length = 1, max_length = clipboard.MOST_LETTERS)]


@device_router.put("/clipboard")
def write_clipboard(body: ClipboardText, _device: dict = Depends(_this_device)) -> dict:
    """Says which change this was, so that the device does not fetch its own text."""
    _shared()
    try:
        clipboard.write(body.text)
    except clipboard.Busy:
        raise _clipboard_busy() from None
    return {"mark": clipboard.mark()}


@device_router.get("/models")
async def models(_device: dict = Depends(_this_device)) -> dict:
    """What can answer: the models on this computer, then the ones behind its connections."""
    from routes.inference import _openai_catalog_with_aliases

    listed = [
        {
            "id": entry["id"],
            "name": entry.get("display_name") or entry["id"],
            "loaded": bool(entry.get("loaded")),
            "quant": entry.get("quant"),
            "context": entry.get("context_length") or entry.get("max_context_length"),
            "sees": bool((entry.get("capabilities") or {}).get("vision")),
            "efforts": efforts.stops(entry.get("capabilities")),
            "usual": efforts.usual(entry.get("capabilities")),
        }
        for entry in await _openai_catalog_with_aliases(quant_pins = True)
        if not entry.get("task")
    ]
    from storage import providers_db

    await servers.ask(await asyncio.to_thread(providers_db.list_providers))
    listed += await asyncio.to_thread(_connection_models)
    return {
        "models": [{k: v for k, v in item.items() if v is not None} for item in listed],
        "now": await asyncio.to_thread(turns.running_model),
    }


def _connection_models() -> list[dict]:
    from urllib.parse import quote

    from core.inference.providers import only_speaks
    from routes.inference import _CONNECTION_MODEL_PREFIX
    from storage import providers_db

    return [
        {
            # As encodeURIComponent writes it, so the id is the one Chat saves.
            "id": f"{_CONNECTION_MODEL_PREFIX}{provider['id']}::{quote(name, safe = _URI_SAFE)}",
            "name": name.rsplit("/", 1)[-1],
            "loaded": True,
            "sees": True,
            "from": provider["display_name"],
            "kind": provider["provider_type"],
            # Only said when it is so: whether the words stay in the house.
            "near": servers.is_near(provider.get("base_url")) or None,
            "state": servers.state(provider),
            "context": getattr(servers.said(provider, name), "context", None),
            "efforts": efforts.connection_stops(provider["provider_type"], name, provider),
            "usual": efforts.connection_usual(provider["provider_type"], name, provider),
        }
        for provider in providers_db.list_providers()
        if provider["is_enabled"] and not only_speaks(provider["provider_type"])
        for name in provider.get("models") or []
        if isinstance(name, str)
    ]


def _project(project_id: Optional[str]) -> Optional[dict]:
    from storage import studio_db

    return studio_db.get_chat_project(project_id) if project_id else None


class NewProject(_Body):
    name: Annotated[str, Field(min_length = 1, max_length = 80)]


@device_router.post("/projects", status_code = 201)
def new_project(body: NewProject, _device: dict = Depends(_this_device)) -> dict:
    """Start a project in a new, empty folder. It is in the list on every device a moment later."""
    from core import new_project as making

    try:
        made = making.make(body.name)
    except making.NotMade as no:
        raise HTTPException(status_code = 409, detail = {"code": "not_made", "message": str(no)}) from no
    return {"id": made["id"], "name": made["name"], "folder": made.get("workingFolder")}


class CopiedProject(_Body):
    repository: Annotated[str, Field(min_length = 3, max_length = 200)]
    sendsWork: bool = False


@device_router.post("/projects/copy", status_code = 201)
def copy_project(body: CopiedProject, _device: dict = Depends(_this_device)) -> dict:
    """The same with a copy of a repository in it. This goes on here when the device stops waiting for it."""
    from core import new_project as making

    try:
        made = making.copy(body.repository, body.sendsWork)
    except making.NotMade as no:
        raise HTTPException(status_code = 409, detail = {"code": "not_made", "message": str(no)}) from no
    return {"id": made["id"], "name": made["name"], "folder": made.get("workingFolder")}


class ProjectHabits(_Body):
    sendsWork: bool


@device_router.patch("/projects/{project_id}")
def change_project(project_id: str, body: ProjectHabits, _device: dict = Depends(_this_device)) -> dict:
    from storage import studio_db

    changed = studio_db.update_chat_project(project_id, {"sendsWork": body.sendsWork})
    if changed is None:
        raise HTTPException(status_code = 404, detail = {"code": "gone", "message": "This project no longer exists."})
    return {"id": changed["id"], "sendsWork": changed["sendsWork"]}


def _with_github(work, *asked):
    from core.github_account import GitHubError

    try:
        return work(*asked)
    except GitHubError as no:
        raise HTTPException(status_code = 409, detail = {"code": "github", "message": str(no)}) from no


@device_router.get("/github")
def github(_device: dict = Depends(_this_device)) -> dict:
    """Whether this computer is signed in to GitHub, and which ways in it has."""
    from core import github_account

    now = github_account.status()
    return {"login": now["login"], "code": now["code"], "tokenUrl": now["tokenUrl"]}


@device_router.post("/github/code")
def github_code(_device: dict = Depends(_this_device)) -> dict:
    from core import github_account

    # A device may bring the first account, never put another one in its place.
    if github_account.connected():
        raise HTTPException(status_code = 409, detail = {"code": "github", "message": "GitHub is already connected."})
    return _with_github(github_account.start_code)


@device_router.post("/github/code/{flow_id}")
def github_code_state(flow_id: str, _device: dict = Depends(_this_device)) -> dict:
    from core import github_account

    now = _with_github(github_account.poll_code, flow_id)
    return {"pending": now["pending"], "wait": now.get("wait"), "login": now.get("login")}


@device_router.get("/github/repositories")
def github_repositories(
    q: Annotated[str, Query(max_length = 200)] = "", _device: dict = Depends(_this_device)
) -> dict:
    from core import github_account

    return {"repositories": _with_github(github_account.repositories, q, 60)}


@device_router.get("/connectors")
def connectors(
    projectId: Annotated[Optional[str], Query(max_length = 256)] = None,
    _device: dict = Depends(_this_device),
) -> dict:
    """The connected apps, by name. Where they are and what opens them stays on the computer."""
    from storage import mcp_servers_db

    allowed = (_project(projectId) or {}).get("mcpServerIds")
    listed = [
        {
            "id": row["id"],
            "name": row["display_name"],
            "on": bool(row["is_enabled"]),
            "kind": row.get("connector_id") or row.get("builtin_id"),
        }
        for row in mcp_servers_db.list_servers()
        if not isinstance(allowed, list) or row["id"] in allowed
    ]
    usual = turns._settings({}, None)
    return {
        "connectors": [{k: v for k, v in one.items() if v is not None} for one in listed],
        # What a new chat has without a word said about it.
        "usual": (
            []
            if usual.get("mcpEnabledForChat") is not True
            else usual.get("mcpChatServerIds")
            if isinstance(usual.get("mcpChatServerIds"), list)
            else [one["id"] for one in listed if one["on"]]
        ),
    }


def _skills(project_id: Optional[str]) -> list[dict]:
    from core.inference.skills import list_skills, project_skills, project_skills_scope

    project = _project(project_id)
    with project_skills_scope(project_skills(project) if project else None):
        return [
            skill
            for skill in list_skills()
            if skill["valid"] and not skill["shadowed"] and skill.get("user_invocable") is not False
        ]


@device_router.get("/skills")
def skills(
    projectId: Annotated[Optional[str], Query(max_length = 256)] = None,
    _device: dict = Depends(_this_device),
) -> dict:
    return {
        "skills": [
            {"name": s["name"], "about": s["description"], "on": s["enabled"], "source": s["source"]}
            for s in _skills(projectId)
        ]
    }


@device_router.get("/skills/{name}")
def skill(
    name: str,
    projectId: Annotated[Optional[str], Query(max_length = 256)] = None,
    _device: dict = Depends(_this_device),
) -> dict:
    """What it tells the model to do."""
    from core.inference.skills import (
        SkillError, project_skills, project_skills_scope, read_skill_manifest,
    )

    if not any(one["name"] == name for one in _skills(projectId)):
        raise HTTPException(status_code = 404, detail = {"code": "no_skill", "message": "This skill no longer exists."})
    project = _project(projectId)
    try:
        with project_skills_scope(project_skills(project) if project else None):
            found = read_skill_manifest(name)
    except SkillError:
        raise HTTPException(
            status_code = 409, detail = {"code": "unreadable", "message": "This skill can't be read."}
        ) from None
    return {"name": name, "about": found["description"], "text": found["instructions"]}


class SkillSwitch(_Body):
    on: StrictBool


@device_router.put("/skills/{name}")
def switch_skill(name: str, body: SkillSwitch, _device: dict = Depends(_this_device)) -> dict:
    from core.inference.skills import SkillError, set_skill_enabled
    from routes.skills import _invalidate_catalog

    try:
        changed = set_skill_enabled(name, body.on)
    except SkillError:
        raise HTTPException(status_code = 404, detail = {"code": "no_skill", "message": "This skill no longer exists."}) from None
    _invalidate_catalog()
    return {"name": name, "on": changed["enabled"]}


def _behind(task: Any, lines: int) -> dict:
    from core.inference.tool_loop_controller import redact_studio_credentials

    data = task.public(lines)
    told = {
        "id": data["id"],
        "kind": data["kind"],
        "command": redact_studio_credentials(data["command"]),
        "state": data["state"],
        "at": int(data["started_at"] * 1000),
        "ms": int(data["elapsed_s"] * 1000),
        "code": data["exit_code"],
        "by": data["stopped_by"],
        "lines": data["output_lines"],
        "tail": redact_studio_credentials(data["tail"]) or None,
    }
    return {key: value for key, value in told.items() if value is not None}


@device_router.get("/threads/{thread_id}/background")
def background(
    thread_id: str,
    lines: Annotated[int, Query(ge = 0, le = 400)] = 60,
    _device: dict = Depends(_this_device),
) -> dict:
    """The commands of a chat that went on running behind its answers, newest first."""
    from core.inference.tool_tasks import thread_tasks

    return {"tasks": [_behind(task, lines) for task in reversed(thread_tasks(thread_id))]}


@device_router.post("/threads/{thread_id}/background/{task_id}/stop")
def stop_background(thread_id: str, task_id: str, _device: dict = Depends(_this_device)) -> dict:
    from core.inference.tool_tasks import get_task

    task = get_task(task_id)
    if task is None or task.thread_id != thread_id:
        raise HTTPException(status_code = 404, detail = {"code": "no_task", "message": "This task has already ended."})
    task.stop("user")
    return _behind(task, 0)


@device_router.get("/websites")
def websites(_device: dict = Depends(_this_device)) -> dict:
    """What is being built here and can be looked at from the phone."""
    from core.inference import websites as known

    return {
        "sites": [
            {
                key: value
                for key, value in {
                    "port": site.port,
                    "title": site.title,
                    "page": site.page,
                    "thread": site.thread,
                    "project": site.project,
                }.items()
                if value
            }
            for site in known.current(fresh = True)
        ]
    }


def _no_site(gone: NoSite) -> HTTPException:
    return HTTPException(status_code = 404, detail = {"code": "no_site", "message": str(gone)})


@device_router.post("/websites/{port}/visits/{visit}")
async def visit_website(
    port: int, visit: str, request: Request, device: dict = Depends(_this_device)
) -> StreamingResponse:
    from core.inference import websites as known

    first = await request.body()
    try:
        site = await asyncio.to_thread(known.on_port, port)
        if site is None:
            raise NoSite("This website is no longer running.")
        answers = await visits.begin(device["id"], visit, site.address, first)
    except NoSite as gone:
        raise _no_site(gone) from None
    return StreamingResponse(answers, media_type = "application/octet-stream")


@device_router.post("/websites/visits/{visit}", status_code = 204)
async def say_to_website(visit: str, request: Request, device: dict = Depends(_this_device)) -> Response:
    try:
        await visits.say(device["id"], visit, await request.body())
    except NoSite as gone:
        raise _no_site(gone) from None
    return Response(status_code = 204)


def _told() -> dict:
    from core import chat_memory
    from utils.device_sync_settings import get_client_preferences

    everywhere = get_client_preferences().get("globalSystemPrompt")
    text = everywhere.get("systemPrompt") if isinstance(everywhere, dict) else None
    known = chat_memory.read()
    return {
        "text": text if isinstance(text, str) else "",
        "memory": {
            "on": chat_memory.enabled(),
            "revision": known["revision"],
            "facts": [
                {"key": key, "text": entry["value"]}
                for key, entry in sorted(
                    known["entries"].items(), key = lambda item: -item[1]["updated_at"]
                )
            ],
        },
    }


@device_router.get("/instructions")
def instructions(_device: dict = Depends(_this_device)) -> dict:
    """What every chat is told first, and what the model remembers of the person."""
    return _told()


class Instructions(_Body):
    text: Optional[Annotated[str, Field(max_length = 20_000)]] = None
    memory: Optional[StrictBool] = None
    # One remembered thing, or "*" for all of them. The revision is the one the phone has seen.
    forget: Optional[Annotated[str, Field(pattern = r"^(\*|[a-z][a-z0-9_]{0,63})$")]] = None
    revision: Optional[Annotated[int, Field(strict = True, ge = 0)]] = None


@device_router.put("/instructions")
def change_instructions(body: Instructions, _device: dict = Depends(_this_device)) -> dict:
    from core import chat_memory
    from storage import studio_db
    from utils.device_sync_settings import get_client_preferences, update_client_preferences

    if body.forget is not None:
        try:
            if body.revision is None:
                raise ValueError("Read it before changing it.")
            if body.forget == "*":
                chat_memory.clear(None, body.revision)
            else:
                chat_memory.update(None, body.forget, None, body.revision)
        except ValueError:
            raise HTTPException(
                status_code = 409,
                detail = {"code": "changed", "message": "Memory has changed in the meantime. Review it again."},
            ) from None
    if body.text is not None:
        everywhere = get_client_preferences().get("globalSystemPrompt")
        everywhere = everywhere if isinstance(everywhere, dict) else {}
        # The names a text fills in ({{…}}) are set on the desktop and stay as they are.
        update_client_preferences({"globalSystemPrompt": {**everywhere, "systemPrompt": body.text.strip()}})
    if body.memory is not None:
        studio_db.upsert_app_settings({"learned_memory_enabled": body.memory}, read_back = False)
    return _told()


class LoadRequest(_Body):
    model: Annotated[str, Field(min_length = 1, max_length = 1000)]


@device_router.post("/load")
async def load(
    body: LoadRequest,
    request: Request,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    """Start a downloaded model with its saved settings. It never downloads one."""
    from routes.inference import (
        _maybe_auto_switch_model,
        allow_model_switch_for_request,
        disable_auto_download_for_request,
    )

    allow_model_switch_for_request(request.scope)
    disable_auto_download_for_request(request.scope)
    await _maybe_auto_switch_model(body.model, request, current_subject)
    return _me(device)


@device_router.post("/unload")
async def unload(
    device: dict = Depends(_this_device), current_subject: str = Depends(get_current_subject)
) -> dict:
    from models.inference import UnloadRequest
    from routes.inference import _loaded_slot_ident, _unload_model_impl

    name = _loaded_slot_ident()
    if name:
        await _unload_model_impl(UnloadRequest(model_path = name), current_subject)
    return _me(device)


@device_router.get("/image-models")
async def image_models(_device: dict = Depends(_this_device)) -> dict:
    """The downloaded models that make pictures from words."""
    return {"models": await asyncio.to_thread(images.listed)}


@device_router.post("/image-models/{mark}/start", status_code = 202)
async def start_image_model(
    mark: str,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    """How far it is, the phone reads from the images' own load progress."""
    pick = await asyncio.to_thread(images.find, mark)
    if pick is None:
        raise HTTPException(status_code = 404, detail = "This model is no longer on the computer.")
    await images.start(pick, current_subject)
    return _me(device)


@device_router.post("/image-models/stop")
async def stop_image_model(
    device: dict = Depends(_this_device), current_subject: str = Depends(get_current_subject)
) -> dict:
    from routes.inference import unload_diffusion_model

    await unload_diffusion_model(None, current_subject = current_subject, via_api_key = False)
    return _me(device)


def _private(thread_id: str, device: dict) -> private.Chat:
    try:
        return private.get(thread_id, device["id"])
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None


@device_router.get("/threads/{thread_id}")
def thread(thread_id: str, _device: dict = Depends(_this_device)) -> dict:
    from storage.studio_db import get_chat_project

    saved = _thread(thread_id)
    project = get_chat_project(saved["projectId"]) if saved.get("projectId") else None
    messages, run = overview.thread_views(thread_id, overview.RunWatch())
    shown, more = overview.page(messages, None)
    return {
        "thread": overview.thread_head(saved, project),
        "messages": shown,
        "more": more,
        "run": run["id"] if run else None,
    }


@device_router.get("/threads/{thread_id}/older")
def older(
    thread_id: str, before: Annotated[str, Query(max_length = 256)],
    _device: dict = Depends(_this_device),
) -> dict:
    _thread(thread_id)
    messages, _run = overview.thread_views(thread_id, overview.RunWatch())
    shown, more = overview.page(messages, before)
    return {"messages": shown, "more": more}


@device_router.get("/threads/{thread_id}/live")
async def thread_live(
    thread_id: str, beat: int = _BEAT, device: dict = Depends(_this_device)
) -> StreamingResponse:
    if private.is_private(thread_id):
        chat = _private(thread_id, device)
        return StreamingResponse(private.follow(chat, device["id"], beat), media_type = _NDJSON)
    await asyncio.to_thread(_thread, thread_id)
    return StreamingResponse(overview.follow_thread(thread_id, device["id"], beat), media_type = _NDJSON)


def _message(thread_id: str, message_id: str, device: dict) -> dict:
    from storage.studio_db import get_chat_message

    if private.is_private(thread_id):
        try:
            return private.message(_private(thread_id, device), message_id)
        except turns.TurnRefused as refused:
            raise _refuse(refused) from None
    message = get_chat_message(thread_id, message_id)
    if message is None:
        raise HTTPException(status_code = 404, detail = {"code": "no_message", "message": "This message no longer exists."})
    return message


@device_router.get("/threads/{thread_id}/messages/{message_id}/whole")
def whole_step(
    thread_id: str, message_id: str, step: Annotated[str, Query(max_length = 400)],
    device: dict = Depends(_this_device),
) -> dict:
    """One tool step uncut, for when the person opens it."""
    from core.linked_devices.folding import with_folded

    [message] = with_folded([_message(thread_id, message_id, device)])
    for part in message.get("content") or []:
        if isinstance(part, dict) and part.get("toolCallId") == step:
            text, _pictures = view._result(part.get("result"))
            return {"args": part.get("args") or {}, "out": text if text is not None else part.get("live")}
    raise HTTPException(status_code = 404, detail = {"code": "no_step", "message": "This step no longer exists."})


@device_router.get("/threads/{thread_id}/messages/{message_id}/pictures/{name}")
def picture(
    thread_id: str, message_id: str, name: str,
    thumb: Annotated[Optional[int], Query(ge = 32, le = 1024)] = None,
    device: dict = Depends(_this_device),
) -> Response:
    from core.linked_devices.folding import with_folded

    message = _message(thread_id, message_id, device)
    # While an answer is still going on, what it looked at is only in its run.
    data = view.find_picture(message, name) or view.find_picture(with_folded([message])[0], name)
    head, _, body = (data or "").partition(",")
    if not body or ";base64" not in head:
        raise HTTPException(status_code = 404, detail = {"code": "no_picture", "message": "This image no longer exists."})
    raw = base64.b64decode(body)
    small = view.small_picture(raw, thumb) if thumb else None
    return Response(
        small or raw,
        media_type = "image/webp" if small else head[len("data:") :].split(";")[0],
        headers = {"ETag": f'"{name}{f"-{thumb}" if small else ""}"'},
    )


def _timezone(request: Request) -> str:
    from zoneinfo import ZoneInfo

    name = request.headers.get("x-timezone", "")
    try:
        ZoneInfo(name)
    except Exception:  # noqa: BLE001 - an unknown name falls back to UTC
        return "UTC"
    return name


@device_router.post("/turn", status_code = 202)
async def turn(
    body: turns.Turn,
    request: Request,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    try:
        if body.private or private.is_private(body.threadId):
            return await private.start_turn(
                body, request.app, current_subject,
                device_id = device["id"], level = device["level"], timezone = _timezone(request),
            )
        return await turns.start_turn(
            body, request, current_subject, level = device["level"], timezone = _timezone(request)
        )
    except turns.TurnRefused as refused:
        if refused.code != "busy" or not body.wait or private.is_private(body.threadId):
            raise _refuse(refused) from None
    try:
        await asyncio.to_thread(
            queue.add, body, device_id = device["id"], timezone = _timezone(request)
        )
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None
    queue.pump(body.threadId or "", request, current_subject)
    return {
        "threadId": body.threadId, "messageId": body.messageId, "runId": body.runId, "waiting": True
    }


class WordsRequest(_Body):
    project: Id
    paths: Annotated[list[Annotated[str, Field(min_length = 1, max_length = 4096)]], Field(min_length = 1, max_length = 500)]
    model: Optional[Annotated[str, Field(max_length = 400)]] = None


@device_router.post("/words")
async def words(
    body: WordsRequest,
    request: Request,
    _device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    """What to call the changes in these files, in the words of the model."""
    from routes import project_git as git_routes

    changes = await asyncio.to_thread(git_routes.draft, body.project, git_routes.DraftRequest(paths = body.paths))
    asked = f"<diff>\n{changes['text']}\n</diff>\n\n{short.COMMIT_ASK}"
    try:
        reply = await short.ask(body.model, short.COMMIT, asked, 400, request, current_subject)
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None
    return {"text": short.commit_words(reply)}


class SendNowRequest(_Body):
    # None is everything that waits.
    ids: Optional[Annotated[list[Id], Field(min_length = 1, max_length = queue.MOST)]] = None


@device_router.post("/threads/{thread_id}/queue/send")
async def send_now(
    thread_id: str,
    body: SendNowRequest,
    request: Request,
    _device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    """These go now: the answer being written stops, and they go together as one message."""
    from routes.chat_generation_runs import cancel_chat_generation_run
    from storage import chat_generation_runs_db as runs

    if not await asyncio.to_thread(queue.send_now, thread_id, body.ids):
        raise HTTPException(status_code = 404, detail = {"code": "sent", "message": "This message was already sent."})
    for run in await asyncio.to_thread(runs.list_active, thread_id):
        await asyncio.to_thread(cancel_chat_generation_run, run["id"], request, current_subject)
    queue.pump(thread_id, request, current_subject)
    return {"sent": True}


@device_router.delete("/threads/{thread_id}/queue/{item_id}")
def take_back(thread_id: str, item_id: str, _device: dict = Depends(_this_device)) -> dict:
    """Out of the queue; the answer is what it said, so it can be changed and sent again."""
    body = queue.take(thread_id, item_id)
    if body is None:
        raise HTTPException(status_code = 404, detail = {"code": "sent", "message": "This message was already sent."})
    return body


class RetryRequest(_Body):
    # The question to answer again.
    messageId: Id
    runId: Annotated[str, Field(pattern = r"^[A-Za-z0-9_-]{8,64}$")]
    model: Optional[str] = Field(default = None, max_length = 1000)
    effort: Optional[turns.Effort] = None


@device_router.post("/threads/{thread_id}/retry", status_code = 202)
async def retry(
    thread_id: str,
    body: RetryRequest,
    request: Request,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    asked = turns.Turn(
        threadId = thread_id, messageId = body.runId, runId = body.runId, model = body.model,
        effort = body.effort,
    )
    try:
        if private.is_private(thread_id):
            return await private.answer_again(
                asked, _private(thread_id, device), body.messageId, request.app, current_subject,
                level = device["level"], timezone = _timezone(request),
            )
        return await turns.answer_again(
            asked, thread_id, body.messageId, request, current_subject,
            level = device["level"], timezone = _timezone(request),
        )
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None


class StopRequest(_Body):
    runId: Id


@device_router.post("/stop")
async def stop(
    body: StopRequest,
    request: Request,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    from routes.chat_generation_runs import cancel_chat_generation_run

    if private.stop(body.runId, device["id"]):
        return {"status": "cancelling"}
    run = await asyncio.to_thread(cancel_chat_generation_run, body.runId, request, current_subject)
    return {"status": run["status"]}


class ApproveRequest(_Body):
    id: Id
    decision: Literal["allow", "deny"]


@device_router.post("/approve")
def approve(body: ApproveRequest, device: dict = Depends(_this_device)) -> dict:
    """Answers the one step that was shown, never "everything from now on"."""
    from state.tool_approvals import resolve_tool_decision, tool_decision_grants_host_access

    outside = body.decision == "allow" and tool_decision_grants_host_access(body.id)
    if outside and device["level"] != "full":
        raise HTTPException(
            status_code = 403,
            detail = {
                "code": "not_allowed",
                "needs": "full",
                "message": "This step accesses files outside the project folder.",
            },
        )
    if not resolve_tool_decision(body.id, body.decision):
        raise HTTPException(
            status_code = 409,
            detail = {"code": "answered", "message": "This request was already answered or has expired."},
        )
    return {"resolved": True}


class ThreadChange(_Body):
    title: Optional[Annotated[str, Field(min_length = 1, max_length = 300)]] = None
    archived: Optional[StrictBool] = None
    pinned: Optional[StrictBool] = None
    # Null takes the chat out of its project.
    projectId: Optional[Id] = None
    effort: Optional[turns.Effort] = None
    mode: Optional[turns.Mode] = None
    search: Optional[StrictBool] = None
    files: Optional[StrictBool] = None
    connectors: Optional[Annotated[list[Id], Field(max_length = 200)]] = None


@device_router.patch("/threads/{thread_id}")
async def change_thread(
    thread_id: str, body: ThreadChange, device: dict = Depends(_this_device)
) -> dict:
    try:
        if private.is_private(thread_id):
            chat = _private(thread_id, device)
            if body.connectors:
                now = await asyncio.to_thread(private.settings_of, chat)
                turns.check_connectors(body.connectors, now, device["level"])
            return private.change(
                chat, title = (body.title or "").strip() or None, settings = turns.chosen_settings(body)
            )
        return await asyncio.to_thread(_change_kept, thread_id, body, device["level"])
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None


def _change_kept(thread_id: str, body: ThreadChange, level: str) -> dict:
    from storage import studio_db

    saved = _thread(thread_id)
    patch: dict[str, Any] = {}
    if body.title is not None:
        patch["title"] = body.title.strip() or saved["title"]
    if body.archived is not None:
        patch["archived"] = body.archived
    if "projectId" in body.model_fields_set:
        project = studio_db.get_chat_project(body.projectId) if body.projectId else None
        if body.projectId and project is None:
            raise HTTPException(status_code = 404, detail = {"code": "no_project", "message": "This project no longer exists."})
        # A chat without a folder does not get one from a phone.
        if project is not None and project.get("workingFolder") and saved.get("projectId") != project["id"]:
            raise HTTPException(
                status_code = 403,
                detail = {"code": "not_allowed", "message": "To move a chat into a project with a folder, use the computer."},
            )
        patch["projectId"] = body.projectId
    if body.connectors:
        turns.check_connectors(body.connectors, turns._settings(saved, None), level)
    settings = turns.chosen_settings(body)
    if patch or settings:
        turns.keep_settings(thread_id, settings, patch)
    if body.mode is not None:
        from routes.inference import change_running_permission
        from storage import chat_generation_runs_db as runs

        for run in runs.list_active(thread_id):
            change_running_permission(run["id"], body.mode)
    if body.pinned is not None:
        _pin(thread_id, body.pinned)
    changed = _thread(thread_id)
    project = studio_db.get_chat_project(changed["projectId"]) if changed.get("projectId") else None
    return overview.thread_head(changed, project)


def _pin(thread_id: str, pinned: bool) -> None:
    from storage import studio_db

    ids = [i for i in studio_db.get_chat_pins() or [] if i != thread_id]
    studio_db.upsert_chat_settings_merge({"pinnedChatIds": [thread_id, *ids] if pinned else ids})


@device_router.delete("/threads/{thread_id}", status_code = 204)
async def delete_thread(
    thread_id: str,
    request: Request,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> Response:
    from routes.chat_history import ChatDeleteRequest, delete_threads

    if private.is_private(thread_id):
        private.end(_private(thread_id, device))
        return Response(status_code = 204)
    await delete_threads(ChatDeleteRequest(ids = [thread_id]), request, current_subject)
    await asyncio.to_thread(queue.forget, thread_id)
    await asyncio.to_thread(project_pull.forget, thread_id)
    return Response(status_code = 204)


@device_router.post("/threads/{thread_id}/keep")
async def keep_thread(thread_id: str, device: dict = Depends(_this_device)) -> dict:
    """A private chat the person wants after all."""
    chat = _private(thread_id, device)
    try:
        kept = await asyncio.to_thread(private.keep, chat)
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None
    if kept["settings"]:
        await asyncio.to_thread(turns.keep_settings, kept["threadId"], kept["settings"])
    private.end(chat)
    return {"threadId": kept["threadId"], "title": kept["title"]}


class ForkRequest(_Body):
    messageId: Id
    newThreadId: Annotated[str, Field(pattern = r"^[A-Za-z0-9_-]{8,64}$")]


@device_router.post("/threads/{thread_id}/fork")
def fork(
    thread_id: str,
    body: ForkRequest,
    _device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    from routes.chat_history import ChatForkRequest, fork_thread

    made = fork_thread(
        thread_id,
        ChatForkRequest(
            messageId = body.messageId, newThreadId = body.newThreadId, createdAt = turns.now_ms()
        ),
        current_subject,
    )
    return {"threadId": made.thread.id, "title": made.thread.title}


class PinRequest(_Body):
    messageId: Id
    pinned: StrictBool


@device_router.put("/threads/{thread_id}/pins")
def pin_answer(thread_id: str, body: PinRequest, _device: dict = Depends(_this_device)) -> dict:
    from storage import pinned_answers_db

    _thread(thread_id)
    return {"pins": pinned_answers_db.pin(thread_id, [body.messageId], body.pinned)}


class RewindRequest(_Body):
    messageId: Id


class RewindFilesRequest(_Body):
    messageId: Optional[Id] = None
    # Puts the files forward again: the "undoTurn" of the answer before.
    undoTurn: Optional[Annotated[str, Field(pattern = r"^rewind:[0-9a-f]{32}$")]] = None


def _rewound(thread_id: str, turn_ids: list[str], subject: str, *, look: bool) -> dict:
    from routes.chat_history import ChatRewindRequest, rewind_thread_files

    return rewind_thread_files(thread_id, ChatRewindRequest(turn_ids = turn_ids, dry_run = look), subject)


@device_router.post("/threads/{thread_id}/rewind")
def look_back(
    thread_id: str,
    body: RewindRequest,
    device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    """The files that were changed since a message. Nothing happens to them here."""
    _thread(thread_id)
    try:
        since = rewind.turns_since(thread_id, body.messageId)
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None
    return {
        **rewind.told(_rewound(thread_id, since, current_subject, look = True), kept = True),
        "mayUndo": device["level"] == access.FULL,
    }


@device_router.post("/threads/{thread_id}/rewind/files")
def rewind_files(
    thread_id: str,
    body: RewindFilesRequest,
    _device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    _thread(thread_id)
    try:
        since = [body.undoTurn] if body.undoTurn else rewind.turns_since(thread_id, body.messageId or "")
    except turns.TurnRefused as refused:
        raise _refuse(refused) from None
    return rewind.told(_rewound(thread_id, since, current_subject, look = False), kept = False)


@device_router.get("/search")
def search(
    q: Annotated[str, Query(min_length = 1, max_length = 200)],
    _device: dict = Depends(_this_device),
) -> dict:
    """Chats whose title or words hold every word asked for, newest first."""
    from storage import studio_db

    words = [w for w in q.split() if w][:8]
    like = [f"%{re.sub(r'([%_!])', r'!\1', w)}%" for w in words]
    conn = studio_db.get_connection()
    try:
        titled = conn.execute(
            "SELECT id, title, COALESCE(updated_at, created_at) AS at FROM chat_threads WHERE "
            + " AND ".join("title LIKE ? ESCAPE '!'" for _ in like)
            + " ORDER BY at DESC LIMIT 40",
            like,
        ).fetchall()
        said = conn.execute(
            "SELECT m.thread_id, m.id, m.content_json, m.created_at AS at, t.title "
            "FROM chat_messages m JOIN chat_threads t ON t.id = m.thread_id WHERE "
            + " AND ".join("m.content_json LIKE ? ESCAPE '!'" for _ in like)
            + " ORDER BY m.created_at DESC LIMIT 200",
            like,
        ).fetchall()
    finally:
        conn.close()
    found = {row["id"]: {"id": row["id"], "title": row["title"], "at": row["at"]} for row in titled}
    for row in said:
        if len(found) >= 60 and row["thread_id"] not in found:
            continue
        line = _around(row["content_json"], words)
        if line is None:
            continue
        entry = found.setdefault(
            row["thread_id"], {"id": row["thread_id"], "title": row["title"], "at": row["at"]}
        )
        if "line" not in entry:
            entry.update(line = line, messageId = row["id"])
    return {"found": sorted(found.values(), key = lambda e: -(e["at"] or 0))}


def _around(content_json: str, words: list[str]) -> Optional[str]:
    """The words around the first match, or None when only the stored JSON's own names matched."""
    try:
        content = json.loads(content_json)
    except ValueError:
        return None
    parts = content if isinstance(content, list) else [{"type": "text", "text": content}]
    raw = "\n".join(
        str(p.get("text") or "") for p in parts if isinstance(p, dict) and p.get("type") == "text"
    )
    # Asked for with its marks, like ``**kwargs``, it is shown with them.
    for text in (overview.without_marks(raw), " ".join(raw.split())):
        lower = text.lower()
        if all(word.lower() in lower for word in words):
            break
    else:
        return None
    at = lower.index(words[0].lower())
    # A little before it, from the start of a word.
    start = text.rfind(" ", 0, max(0, at - 50)) + 1
    return ("…" if start else "") + text[start : at + 110] + ("…" if len(text) > at + 110 else "")


# Lightest first. The picker's own choice lives in the desktop window, where this route can't see it.
_VOICE_ENGINES = ("gguf", "mtmd", "audiocpp", "transformers")


def _voice_choice(status: dict, language: Optional[str]) -> Optional[tuple[str, str]]:
    """The engine and model that can write down speech right now: one that is running, else one that
    is already on the disk. Never one that would first have to be downloaded."""
    engines = [(name, status.get(name) or {}) for name in _VOICE_ENGINES]
    ready = [(name, engine) for name, engine in engines if engine.get("available")]
    for name, engine in ready:
        if engine.get("loaded_model"):
            return name, engine["loaded_model"]
    english = (language or "").lower().split("-")[0] == "en"
    for name, engine in ready:
        models = [m for m in engine.get("downloaded_models") or [] if english or not m.endswith(".en")]
        if models:
            usual = engine.get("default_model")
            return name, usual if usual in models else models[0]
    return None


@device_router.post("/voice")
async def voice(
    request: Request,
    language: Annotated[Optional[str], Query(max_length = 20)] = None,
    _device: dict = Depends(_this_device),
    current_subject: str = Depends(get_current_subject),
) -> dict:
    """Spoken words as text, with the voice model this computer uses."""
    from routes.inference import stt_status, transcribe_audio_raw

    status = json.loads((await stt_status(model = None, current_subject = current_subject)).body)
    choice = _voice_choice(status, language)
    if choice is None:
        raise HTTPException(
            status_code = 409,
            detail = "Your computer has no speech recognition model yet. Choose one there in Settings > Voice.",
        )
    engine, model = choice
    # Called directly, so nobody else fills in what the address line and the headers would carry.
    answer = await transcribe_audio_raw(
        request, model = model, engine = engine, language = language, current_subject = current_subject,
        title = "Recording", context_length = 0, vocabulary = None,
    )
    heard = json.loads(answer.body) if isinstance(answer, Response) else answer
    return {"text": str(heard.get("text") or "")}


@device_router.get("/voices")
def natural_voices(_device: dict = Depends(_this_device)) -> dict:
    """The voices this computer can read with now. They are downloaded there, not from a phone."""
    from core.inference import natural_voice

    return {
        "voices": [
            {"id": one.id, "name": one.name, "woman": one.woman, "english": one.model == "pocket"}
            for one in natural_voice.here()
        ]
    }


class SpeakRequest(_Body):
    # A few sentences at a time, so the first ones are heard soon.
    text: Annotated[str, Field(min_length = 1, max_length = 1000)]
    voice: Optional[Annotated[str, Field(max_length = 40)]] = None
    language: Optional[Annotated[str, Field(max_length = 35)]] = None


@device_router.post("/speak")
def speak(body: SpeakRequest, _device: dict = Depends(_this_device)) -> Response:
    """[text] as a sound. 409 when the voices here can't read it: the phone has one of its own."""
    from core.inference import natural_voice
    from routes.voice import spoken

    there = natural_voice.here()
    if not there:
        raise HTTPException(status_code = 409, detail = "Your computer has no natural voice yet.")
    voice = next((one for one in there if one.id == body.voice), there[0])
    return spoken(body.text, voice.id, body.language)


assert set(access.LEVELS) == {"watch", "chat", "full"}
