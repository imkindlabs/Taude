# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The computers this one can use. ``router`` is the list; ``far_router`` lets the window of this
computer show another one: every address below ``/far/<computer>`` is answered over there."""

from __future__ import annotations

import asyncio
import re
from typing import Annotated, Any, AsyncIterator, Literal, Optional
from urllib.parse import parse_qs, urlsplit

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from fastapi.responses import JSONResponse, StreamingResponse
from pydantic import BaseModel, ConfigDict, Field, StrictBool
from starlette.requests import ClientDisconnect

from core.computers import line
from core.computers.near import NearError, near
from core.linked_devices import link as own
from loggers import get_logger
from routes.linked_devices import _owner_at_the_computer
from storage import computers_db

logger = get_logger(__name__)

Id = Annotated[str, Field(pattern = r"^[0-9a-f]{16}$")]


class _Body(BaseModel):
    model_config = ConfigDict(extra = "forbid")


router = APIRouter()


def _shown(row: dict, state: Optional[str] = None) -> dict:
    return {
        "id": row["id"], "name": row["name"], "platform": row["platform"], "ssh": row["ssh"],
        "createdAt": row["createdAt"], "lastSeenAt": row["lastSeenAt"], "state": state,
    }


@router.get("")
async def computers(_owner: str = Depends(_owner_at_the_computer)) -> dict:
    rows = await asyncio.to_thread(computers_db.list_all)
    return {"name": await asyncio.to_thread(own.computer_name), "computers": [_shown(row) for row in rows]}


# --- Finding one nearby --------------------------------------------------------------------------


def _near_doors(app: Any) -> dict:
    """Being found needs the door open. It closes again with the window, unless somebody came in."""

    def door() -> Optional[int]:
        return own.status()["wifi"]["port"]

    def closed() -> None:
        if not own.saved()["on"]:
            own.stop()

    def addresses() -> list[str]:
        from lan_access import detect_lan_addresses

        return detect_lan_addresses()

    return {"door": door, "closed": closed, "addresses": addresses}


@router.get("/near")
async def near_state(request: Request, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    """Asked every second while the window is open. The first time opens it."""

    def look() -> dict:
        if near.is_open():
            near.seen()
        else:
            own.start(request.app)
            near.open(name = own.computer_name(), platform = own.platform_name(), **_near_doors(request.app))
        return {**near.state(), "name": own.computer_name(), "problem": own.status()["wifi"]["error"]}

    return await asyncio.to_thread(look)


@router.delete("/near", status_code = 204)
async def near_close(_owner: str = Depends(_owner_at_the_computer)) -> Response:
    await asyncio.to_thread(near.close)
    return Response(status_code = 204)


class AskRequest(_Body):
    id: Id


@router.post("/near/ask")
async def near_ask(body: AskRequest, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    try:
        await near.ask(body.id, keep)
    except NearError as problem:
        raise HTTPException(status_code = 409, detail = str(problem)) from None
    return near.state()


class SameRequest(_Body):
    same: StrictBool


@router.post("/near/same")
async def near_same(body: SameRequest, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    try:
        near.same(body.same)
    except NearError as problem:
        raise HTTPException(status_code = 409, detail = str(problem)) from None
    return near.state()


class AllowRequest(_Body):
    session: Annotated[str, Field(max_length = 64)]
    allow: StrictBool
    level: Literal["watch", "chat", "full"] = "chat"


@router.post("/near/allow")
async def near_allow(
    body: AllowRequest, request: Request, owner: str = Depends(_owner_at_the_computer)
) -> dict:
    """Let somebody in who asks. From now on this computer can be reached, also after a restart."""

    def allow() -> dict:
        near.allow(body.session, body.level if body.allow else None, owner)
        if body.allow:
            own.turn(request.app, on = True)
            logger.info("computers.allowed subject=%s", owner)
        return near.state()

    try:
        return await asyncio.to_thread(allow)
    except NearError as problem:
        raise HTTPException(status_code = 409, detail = str(problem)) from None


# --- One of them ---------------------------------------------------------------------------------


async def _state(computer_id: str) -> str:
    computer = await line.get(computer_id)
    if computer is None:
        return "gone"
    if await computer.hello():
        return "here"
    return computer.problem or "unreachable"


@router.get("/{computer_id}/state")
async def state(computer_id: Id, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    """Whether it answers now. Asked for each one, so a slow one does not hold up the others."""
    return {"state": await _state(computer_id)}


class LinkRequest(_Body):
    # Either the whole link, or an address and the code that is shown there.
    link: Optional[Annotated[str, Field(max_length = 2000)]] = None
    address: Optional[Annotated[str, Field(max_length = 300)]] = None
    code: Optional[Annotated[str, Field(max_length = 60)]] = None


def _read_link(body: LinkRequest) -> tuple[list[str], str]:
    if body.link:
        split = urlsplit(body.link.strip())
        told = parse_qs(split.query)
        if split.scheme != "bleep" or not told.get("c") or not told.get("a"):
            raise HTTPException(status_code = 400, detail = "bad_link")
        places, code = told["a"][0].split(","), told["c"][0]
    else:
        typed = (body.address or "").strip().rstrip("/")
        if not typed or not body.code:
            raise HTTPException(status_code = 400, detail = "bad_link")
        if "://" in typed:
            places = [typed]
        else:
            has_port = re.search(r":\d+$", typed) is not None
            places = [f"http://{typed}"] if has_port else [f"http://{typed}:{port}" for port in own.PORTS]
        code = body.code
    places = [place for place in places if urlsplit(place).scheme in ("http", "https") and urlsplit(place).hostname]
    if not places:
        raise HTTPException(status_code = 400, detail = "bad_link")
    return places[:8], code


@router.post("/link")
async def add_by_link(body: LinkRequest, owner: str = Depends(_owner_at_the_computer)) -> dict:
    places, code = _read_link(body)
    try:
        told = await line.link(
            places, code, name = await asyncio.to_thread(own.computer_name), platform = own.platform_name()
        )
    except line.WrongCode:
        raise HTTPException(status_code = 409, detail = "phone_code") from None
    except line.NotLinked:
        raise HTTPException(status_code = 409, detail = "wrong_code") from None
    except line.Unreachable:
        raise HTTPException(status_code = 504, detail = "unreachable") from None
    row = await asyncio.to_thread(keep, told, places)
    logger.info("computers.linked subject=%s computer=%s", owner, row["id"])
    return _shown(row, "here")


def keep(told: dict, places: list[str], ssh: Optional[dict] = None) -> dict:
    """Remember a computer that said yes. *told* is what its gate answered."""
    import base64

    key = base64.urlsafe_b64decode(told["key"] + "=" * (-len(told["key"]) % 4))
    known = [*places, *(a for a in told.get("addresses") or [] if isinstance(a, str))]
    return computers_db.add(
        device_id = str(told["id"]), key = key, name = str(told.get("computer") or "Computer")[:60],
        platform = str(told.get("platform") or "")[:40], addresses = list(dict.fromkeys(known))[:12], ssh = ssh,
    )


class NameRequest(_Body):
    name: Annotated[str, Field(min_length = 1, max_length = 60)]


@router.patch("/{computer_id}")
async def rename(computer_id: Id, body: NameRequest, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    if not await asyncio.to_thread(computers_db.update, computer_id, name = body.name.strip()):
        raise HTTPException(status_code = 404, detail = "gone")
    line.forget(computer_id)
    row = await asyncio.to_thread(computers_db.get, computer_id)
    return _shown(row)


@router.delete("/{computer_id}", status_code = 204)
async def remove(computer_id: Id, owner: str = Depends(_owner_at_the_computer)) -> Response:
    computer = await line.get(computer_id)
    line.forget(computer_id)
    if computer is not None:
        # So that it is gone from the list over there too. When it is off, it can be removed there later.
        try:
            answer = await asyncio.wait_for(computer.call("DELETE", "/api/linked/me", timeout = 5), 8)
            await answer.close()
        except (line.Unreachable, line.NotLinked, asyncio.TimeoutError):
            pass
    await asyncio.to_thread(computers_db.remove, computer_id)
    logger.info("computers.removed subject=%s computer=%s", owner, computer_id)
    return Response(status_code = 204)


# --- The window onto another computer ------------------------------------------------------------

far_router = APIRouter()

# The name in such an address is itself the ticket, checked by the computer that gave it out, because a
# picture in a page cannot show who asks.
_TICKET = re.compile(r"/(?:api|v1)/(?:inference/)?(?:images|video|audio)/gallery/[^/]+/file-signed")
_NOT_SENT = frozenset(("host", "authorization", "cookie", "origin", "referer", "content-length", "connection"))


async def _may_look(request: Request, path: str) -> None:
    if request.method in ("GET", "HEAD") and _TICKET.fullmatch(path) and request.query_params.get("token"):
        return
    from auth.authentication import authenticated_via_api_key, get_current_subject, security

    credentials = await security(request)
    subject = await get_current_subject(credentials)
    _owner_at_the_computer(request, subject, await authenticated_via_api_key(credentials))


def _away(name: str, code: str) -> JSONResponse:
    text = (
        f"{name} doesn't let this computer in any more. Add it again."
        if code == "not_linked"
        else f"{name} can't be reached. It may be off, asleep or on another network."
    )
    return JSONResponse({"detail": text, "code": code}, status_code = 503, headers = {"x-bleep-far": code})


@far_router.api_route(
    "/{computer_id}/{path:path}", methods = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE"],
    include_in_schema = False,
)
async def far(computer_id: Id, path: str, request: Request) -> Response:
    raw = request.scope.get("raw_path") or request.scope["path"].encode()
    target = "/" + raw.decode("latin-1").split(f"/far/{computer_id}/", 1)[-1]
    await _may_look(request, target)
    computer = await line.get(computer_id)
    if computer is None:
        return _away("That computer", "not_linked")
    if request.url.query:
        target += "?" + request.url.query
    headers = {
        name: value for name, value in request.headers.items()
        if name not in _NOT_SENT and not name.startswith(("sec-", "access-control-"))
    }
    has_body = request.method not in ("GET", "HEAD") and (
        "transfer-encoding" in request.headers or request.headers.get("content-length", "0") != "0"
    )
    sent = asyncio.Event()

    async def body() -> AsyncIterator[bytes]:
        async for piece in request.stream():
            yield piece
        sent.set()

    if not has_body:
        sent.set()
    asked = asyncio.ensure_future(
        computer.call(request.method, target, headers = headers, body = body() if has_body else None)
    )
    try:
        answer = await _unless_gone(request, asked, sent)
    except ClientDisconnect:
        return Response(status_code = 499)
    except line.NotLinked:
        return _away(computer.name, "not_linked")
    except line.Unreachable:
        return _away(computer.name, "unreachable")

    async def pieces() -> AsyncIterator[bytes]:
        try:
            async for piece in answer.pieces:
                yield piece
        finally:
            await answer.close()

    return StreamingResponse(pieces(), status_code = answer.status, headers = answer.headers)


async def _unless_gone(request: Request, asked: "asyncio.Future[Any]", sent: asyncio.Event) -> Any:
    """Stop asking when the window stopped waiting, so nothing goes on over there that nobody wants."""
    try:
        while not asked.done():
            await asyncio.wait((asked,), timeout = 1.0)
            # While the body is still on its way, the stream itself notices.
            if not asked.done() and sent.is_set() and await request.is_disconnected():
                asked.cancel()
                raise ClientDisconnect
        return asked.result()
    except asyncio.CancelledError:
        asked.cancel()
        raise
