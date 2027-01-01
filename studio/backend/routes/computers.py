# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The computers this one can use. ``router`` is the list; ``far_router`` lets the window of this
computer show another one: every address below ``/far/<computer>`` is answered over there."""

from __future__ import annotations

import asyncio
import json
import re
from typing import Annotated, Any, AsyncIterator, Literal, Optional
from urllib.parse import parse_qs, urlsplit

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from fastapi.responses import JSONResponse, StreamingResponse
from pydantic import BaseModel, ConfigDict, Field, StrictBool
from starlette.requests import ClientDisconnect

from core.computers import line
from core.computers.near import NearError, near
from core.linked_devices import clipboard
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
        "id": row["id"], "name": row["name"], "platform": row["platform"],
        "ssh": {"host": row["ssh"]["host"]} if row["ssh"] else None,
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


# --- One that is reached over SSH ----------------------------------------------------------------


@router.get("/ssh")
async def ssh_places(_owner: str = Depends(_owner_at_the_computer)) -> dict:
    """The names this computer's own SSH settings know, and what is going on at the moment."""
    from core.computers import ssh

    if not ssh.available():
        return {"available": False, "hosts": [], "session": None}
    from core.computers import ssh_session

    now = ssh_session.current
    return {
        "available": True, "hosts": await asyncio.to_thread(ssh.hosts),
        "session": now.view() if now is not None else None,
    }


class SshRequest(_Body):
    # A new one, or one from the list that wants to be signed in to again.
    address: Optional[Annotated[str, Field(max_length = 300)]] = None
    computer: Optional[Id] = None
    # Put this computer's own copy of Taude there again, as the one there is older.
    update: StrictBool = False


@router.post("/ssh")
async def ssh_start(body: SshRequest, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    from core.computers import ssh, ssh_session

    if body.computer:
        row = await asyncio.to_thread(computers_db.get, body.computer)
        if row is None or not row["ssh"]:
            raise HTTPException(status_code = 404, detail = "gone")
        if body.update:
            known = await line.get(body.computer)
            # Never put an older one over a newer one.
            if known is None or known.age != "older":
                raise HTTPException(status_code = 409, detail = "same")
        place = {name: value for name, value in row["ssh"].items() if name != "there"}
    else:
        try:
            if body.update:
                raise ssh.Failed("bad_address")
            place = ssh.place_of(body.address or "")
        except ssh.Failed as problem:
            raise HTTPException(status_code = 400, detail = problem.code) from None
    return (await ssh_session.start(place, keep, body.computer, update = body.update)).view()


class SshAnswer(_Body):
    question: int
    yes: StrictBool = False
    value: Optional[str] = Field(default = None, max_length = 2000, repr = False)
    values: Optional[list[Annotated[str, Field(max_length = 500)]]] = Field(default = None, max_length = 6, repr = False)
    # Leave a key there, so that the password is not asked for again.
    key: StrictBool = False


@router.post("/ssh/answer")
async def ssh_answer(body: SshAnswer, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    from core.computers import ssh_session

    now = ssh_session.current
    said = {"yes": body.yes, "value": body.value, "values": body.values, "key": body.key}
    if now is None or not now.answer(body.question, said):
        raise HTTPException(status_code = 409, detail = "gone")
    await asyncio.sleep(0)
    return now.view()


@router.delete("/ssh", status_code = 204)
async def ssh_stop(_owner: str = Depends(_owner_at_the_computer)) -> Response:
    from core.computers import ssh_session

    await ssh_session.stop()
    return Response(status_code = 204)


# --- One of them ---------------------------------------------------------------------------------


async def _state(computer_id: str, wake: bool) -> dict:
    computer = await line.get(computer_id)
    if computer is None:
        return {"state": "gone"}
    if computer.ssh is not None and not wake:
        from core.computers import ssh

        # Looking at a list signs in nowhere and starts nothing.
        if not ssh.connected(computer_id):
            return {"state": "asleep", "age": computer.age}
    if await computer.hello():
        return {"state": "here", "age": computer.age}
    return {"state": computer.problem or "unreachable"}


@router.get("/{computer_id}/state")
async def state(computer_id: Id, wake: bool = False, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    """Whether it answers now. Asked for each one, so a slow one does not hold up the others."""
    return await _state(computer_id, wake)


class LinkRequest(_Body):
    # Either the whole link, or an address and the code that is shown there.
    link: Optional[Annotated[str, Field(max_length = 2000)]] = None
    address: Optional[Annotated[str, Field(max_length = 300)]] = None
    code: Optional[Annotated[str, Field(max_length = 60)]] = None


def _read_link(body: LinkRequest) -> tuple[list[str], str]:
    if body.link:
        split = urlsplit(body.link.strip())
        told = parse_qs(split.query)
        # The second is what a computer shows that is not updated since the app got its name.
        if split.scheme not in ("taude", "bleep") or not told.get("c") or not told.get("a"):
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


class ClipboardRequest(_Body):
    way: Literal["send", "get"]


@router.post("/{computer_id}/clipboard", status_code = 204)
async def share_clipboard(computer_id: Id, body: ClipboardRequest, _owner: str = Depends(_owner_at_the_computer)) -> Response:
    """Hands the text that was copied here to that computer, or fetches what was copied there."""
    computer = await line.get(computer_id)
    if computer is None:
        raise HTTPException(status_code = 404, detail = "gone")
    try:
        if body.way == "send":
            clip = await asyncio.to_thread(clipboard.read)
            _usable(clip.text, clip.private)
            sent = json.dumps({"text": clip.text}).encode()

            async def text() -> AsyncIterator[bytes]:
                yield sent

            await _said(await computer.call(
                "PUT", _CLIPBOARD, headers = {"content-type": "application/json"}, body = text(), timeout = _CLIPBOARD_SECONDS
            ))
        else:
            told = await _said(await computer.call("GET", _CLIPBOARD, timeout = _CLIPBOARD_SECONDS))
            _usable(told.get("text"), told.get("private") is True)
            await asyncio.to_thread(clipboard.write, told["text"])
    except clipboard.Busy:
        raise HTTPException(status_code = 503, detail = "clipboard_busy") from None
    except (line.Unreachable, line.NotLinked, line.CutOff):
        raise HTTPException(status_code = 503, detail = "unreachable") from None
    return Response(status_code = 204)


_CLIPBOARD = "/api/linked/clipboard"
_CLIPBOARD_SECONDS = 15


def _usable(text: Any, private: bool) -> None:
    if private:
        raise HTTPException(status_code = 409, detail = "clipboard_private")
    if not isinstance(text, str) or not text:
        raise HTTPException(status_code = 409, detail = "clipboard_empty")
    if len(text) > clipboard.MOST_LETTERS:
        raise HTTPException(status_code = 413, detail = "clipboard_long")


async def _said(answer: line.Answer) -> dict:
    told = await answer.json()
    if answer.status == 200:
        return told
    code = (told.get("detail") or {}).get("code") if isinstance(told.get("detail"), dict) else None
    # A Taude from before this has no such address.
    raise HTTPException(status_code = 409, detail = {
        "clipboard_off": "clipboard_off", "clipboard_busy": "clipboard_busy", "too_long": "clipboard_long",
    }.get(code, "clipboard_old" if answer.status == 404 else "failed"))


class NameRequest(_Body):
    name: Annotated[str, Field(min_length = 1, max_length = 60)]


@router.patch("/{computer_id}")
async def rename(computer_id: Id, body: NameRequest, _owner: str = Depends(_owner_at_the_computer)) -> dict:
    if not await asyncio.to_thread(computers_db.update, computer_id, name = body.name.strip()):
        raise HTTPException(status_code = 404, detail = "gone")
    line.forget(computer_id)
    row = await asyncio.to_thread(computers_db.get, computer_id)
    return _shown(row)


_leaving: "set[asyncio.Future]" = set()


@router.delete("/{computer_id}", status_code = 204)
async def remove(computer_id: Id, owner: str = Depends(_owner_at_the_computer)) -> Response:
    computer = await line.get(computer_id)
    line.forget(computer_id)
    if computer is not None and computer.ssh is not None:
        from core.computers import ssh

        # Signing in there can take a while, and the person is done with it.
        work = asyncio.ensure_future(ssh.leave(computer))
        _leaving.add(work)
        work.add_done_callback(_leaving.discard)
    elif computer is not None:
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
    text = {
        "not_linked": f"{name} no longer accepts this computer. Add it again.",
        "sign_in": f"{name} requires you to sign in again.",
    }.get(code, f"{name} can't be reached. It may be off, asleep or on another network.")
    return JSONResponse({"detail": text, "code": code}, status_code = 503, headers = {"x-taude-far": code})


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
    except line.SignIn:
        return _away(computer.name, "sign_in")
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
