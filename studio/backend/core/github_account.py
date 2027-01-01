# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The owner's GitHub account: how the app signed in, and every request made with it.

The sign-in stays in this process. The model asks for an action by name (core/inference/github_tool.py) and never
sees the token, and commands in the folder lock can't reach it.
"""

from __future__ import annotations

import base64
import json
import os
import re
import secrets
import shutil
import subprocess
import threading
import time
from typing import Any, Optional

import httpx

from storage import credential_secrets, studio_db
from utils.account_context import is_owner_context

HOST = "github.com"
WEB = f"https://{HOST}"
API = "https://api.github.com"
SECRET_KIND = "github_account"
SECRET_SCOPE = "owner"
MODELS_MAY_SETTING = "github_models_may"
# An OAuth app's client id is public. Without one, signing in with a code is not offered.
CLIENT_ID = "Ov23lig7HHkvBl6pIy9q"
CLIENT_ID_ENV = "TAUDE_GITHUB_CLIENT_ID"
SCOPES = "repo workflow read:org"
TIMEOUT = 30.0
CLI_TOKEN_SECONDS = 300.0
# A sign-in that ends by itself is renewed this long before, so a request on its way never meets the end of it.
RENEW_BEFORE = 600.0
FULL_NAME = re.compile(r"\A[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}\Z")
NEW_TOKEN_URL = (
    f"{WEB}/settings/personal-access-tokens/new?name=Taude&description=Lets+Taude+work+with+your+repositories"
    "&contents=write&pull_requests=write&issues=write&administration=write&workflows=write&actions=read&metadata=read"
)

_lock = threading.Lock()
_renewing = threading.Lock()
_cli_token: tuple[float, str] = (0.0, "")
_flow: Optional[dict] = None


class GitHubError(Exception):
    def __init__(self, message: str, status: int = 0):
        super().__init__(message)
        self.status = status


SIGN_IN_AGAIN = "Your GitHub sign-in is no longer valid. Reconnect GitHub from the + menu."
LOG_BYTES = 200_000
NOT_CONNECTED = "GitHub is not connected. The user can connect it from the + menu."


def _saved() -> Optional[dict]:
    if not is_owner_context():
        return None
    raw = credential_secrets.get_secret(SECRET_KIND, SECRET_SCOPE)
    try:
        found = json.loads(raw) if raw else None
    except ValueError:
        return None
    return found if isinstance(found, dict) and found.get("login") else None


def cli_path() -> Optional[str]:
    found = shutil.which("gh")
    if found or os.name != "nt":
        return found
    # Installed after this app started, so not on the PATH it was given.
    usual = os.path.join(os.environ.get("PROGRAMFILES", r"C:\Program Files"), "GitHub CLI", "gh.exe")
    return usual if os.path.isfile(usual) else None


def _token_from_cli() -> str:
    """Asked for each time, not kept: signing out of GitHub CLI signs this app out too."""
    global _cli_token
    with _lock:
        until, known = _cli_token
        if known and time.monotonic() < until:
            return known
        gh = cli_path()
        if not gh:
            raise GitHubError("GitHub CLI is no longer installed. Reconnect GitHub.")
        try:
            done = subprocess.run(
                [gh, "auth", "token", "--hostname", HOST],
                capture_output = True,
                text = True,
                encoding = "utf-8",
                errors = "replace",
                timeout = 20,
                stdin = subprocess.DEVNULL,
                creationflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
            )
        except (OSError, subprocess.TimeoutExpired):
            raise GitHubError("GitHub CLI didn't respond. Try again.") from None
        token = done.stdout.strip()
        if done.returncode != 0 or not token:
            raise GitHubError("GitHub CLI is not signed in. Run gh auth login, then try again.")
        _cli_token = (time.monotonic() + CLI_TOKEN_SECONDS, token)
        return token


def _forget_cli_token() -> None:
    global _cli_token
    with _lock:
        _cli_token = (0.0, "")


def _ends_soon(saved: dict) -> bool:
    return bool(saved.get("refresh")) and time.time() > saved.get("until", 0) - RENEW_BEFORE


def _renewed(saved: dict) -> dict:
    """GitHub takes each renewal code once, so one thread asks and the others take what it was given."""
    with _renewing:
        saved = _saved() or saved
        if not _ends_soon(saved):
            return saved
        try:
            found = _sign_in_step(
                "/login/oauth/access_token",
                {"client_id": _client_id(), "grant_type": "refresh_token", "refresh_token": saved["refresh"]},
            )
        except GitHubError:
            # Offline. What is left of the old sign-in still counts.
            if time.time() < saved.get("until", 0):
                return saved
            raise
        if not found.get("access_token"):
            raise GitHubError(SIGN_IN_AGAIN, 401)
        fresh = {**saved, **_kept(found)}
        credential_secrets.upsert_secret(SECRET_KIND, SECRET_SCOPE, json.dumps(fresh))
        return fresh


def _kept(found: dict) -> dict:
    """What is saved of GitHub's answer to a sign-in. Without an end, it is good until the user takes it back."""
    kept = {"token": found["access_token"]}
    if found.get("refresh_token") and found.get("expires_in"):
        kept |= {"refresh": found["refresh_token"], "until": time.time() + int(found["expires_in"])}
    return kept


def token() -> Optional[str]:
    saved = _saved()
    if saved is None:
        return None
    if saved.get("source") == "cli":
        return _token_from_cli()
    if _ends_soon(saved):
        saved = _renewed(saved)
    return saved.get("token") or None


def connected() -> bool:
    return _saved() is not None


def status() -> dict:
    saved = _saved()
    return {
        "connected": saved is not None,
        "login": saved["login"] if saved else None,
        "name": saved.get("name") if saved else None,
        "source": saved.get("source") if saved else None,
        "cli": cli_path() is not None,
        "code": bool(_client_id()),
        "tokenUrl": NEW_TOKEN_URL,
        "modelsMay": models_may(),
    }


def models_may() -> bool:
    """The owner's switch for every chat on this computer, whichever window or phone the message came from."""
    return studio_db.get_app_setting(MODELS_MAY_SETTING, True) is not False


def let_models(may: bool) -> dict:
    studio_db.upsert_app_settings({MODELS_MAY_SETTING: may}, read_back = False)
    return status()


def _message(response: httpx.Response) -> str:
    try:
        body = response.json()
    except ValueError:
        return ""
    if not isinstance(body, dict):
        return ""
    parts = [str(body.get("message") or "")]
    for error in body.get("errors") or []:
        parts.append(str(error.get("message") or error.get("code") or "") if isinstance(error, dict) else str(error))
    return ". ".join(dict.fromkeys(part.strip(". ") for part in parts if part))


def _send(bearer: str, method: str, path: str, **kwargs) -> httpx.Response:
    headers = {
        "Authorization": f"Bearer {bearer}",
        "Accept": kwargs.pop("accept", "application/vnd.github+json"),
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "Taude",
    }
    try:
        # Never followed elsewhere: a moved repository answers with an address on the same host.
        with httpx.Client(base_url = API, timeout = TIMEOUT, follow_redirects = False) as client:
            response = client.request(method, path, headers = headers, **kwargs)
            moved = response.headers.get("location", "")
            if response.status_code in (301, 307, 308) and moved.startswith(f"{API}/"):
                response = client.request(method, moved, headers = headers, **kwargs)
            return response
    except httpx.HTTPError:
        raise GitHubError("GitHub can't be reached. Check the internet connection.") from None


def _checked(response: httpx.Response) -> httpx.Response:
    code = response.status_code
    if code < 300:
        return response
    said = _message(response)
    if code == 401:
        raise GitHubError(SIGN_IN_AGAIN, code)
    if code in (403, 429) and response.headers.get("x-ratelimit-remaining") == "0":
        raise GitHubError("GitHub's rate limit is reached. Try again later.", code)
    if code == 403:
        raise GitHubError(f"Your GitHub sign-in doesn't have permission for this. {said}".strip(), code)
    if code == 404:
        raise GitHubError("Not found on GitHub, or your account doesn't have access to it.", code)
    raise GitHubError(said or f"GitHub returned error {code}.", code)


def request(method: str, path: str, **kwargs) -> Any:
    bearer = token()
    if not bearer:
        raise GitHubError(NOT_CONNECTED)
    text = kwargs.get("accept", "").endswith((".raw", ".diff"))
    try:
        response = _checked(_send(bearer, method, path, **kwargs))
    except GitHubError as exc:
        if exc.status == 401:
            _forget_cli_token()
        raise
    return response.text if text else (response.json() if response.content else None)


def job_log(repository: str, job: int) -> str:
    """The end of what an automatic check wrote. GitHub answers with an address elsewhere, good for a minute,
    which gets no sign-in of ours."""
    bearer = token()
    if not bearer:
        raise GitHubError(NOT_CONNECTED)
    answer = _send(bearer, "GET", f"/repos/{repository}/actions/jobs/{job}/logs")
    place = answer.headers.get("location", "")
    if answer.status_code != 302 or not place.startswith("https://"):
        raise GitHubError("This log is no longer available.")
    end = b""
    try:
        with httpx.Client(timeout = 30) as client, client.stream("GET", place) as log:
            if log.status_code != 200:
                raise GitHubError("This log is no longer available.")
            for block in log.iter_bytes():
                end = (end + block)[-LOG_BYTES:]
    except httpx.HTTPError as exc:
        raise GitHubError("The log could not be read.") from exc
    return end.decode("utf-8", "replace")


def _save(source: str, bearer: str, kept: Optional[dict] = None) -> dict:
    user = _checked(_send(bearer, "GET", "/user")).json()
    bundle = {
        "source": source,
        "login": user["login"],
        "id": user["id"],
        "name": user.get("name") or user["login"],
    }
    if source != "cli":
        bundle |= kept or {"token": bearer}
    credential_secrets.upsert_secret(SECRET_KIND, SECRET_SCOPE, json.dumps(bundle))
    return status()


def connect_cli() -> dict:
    _forget_cli_token()
    return _save("cli", _token_from_cli())


def connect_token(value: str) -> dict:
    value = value.strip()
    if not re.fullmatch(r"[A-Za-z0-9_.-]{20,400}", value):
        raise GitHubError("This isn't a valid GitHub token.")
    try:
        return _save("token", value)
    except GitHubError as exc:
        if exc.status == 401:
            raise GitHubError("GitHub rejected this token.", 401) from None
        raise


def disconnect() -> dict:
    global _flow
    _forget_cli_token()
    _flow = None
    credential_secrets.delete_secret(SECRET_KIND, SECRET_SCOPE)
    return status()


def _client_id() -> str:
    return os.environ.get(CLIENT_ID_ENV, "").strip() or CLIENT_ID


def _sign_in_step(path: str, data: dict) -> dict:
    try:
        response = httpx.post(f"{WEB}{path}", data = data, headers = {"Accept": "application/json"}, timeout = TIMEOUT)
        body = response.json()
    except (httpx.HTTPError, ValueError):
        raise GitHubError("GitHub can't be reached. Check the internet connection.") from None
    return body if isinstance(body, dict) else {}


def start_code() -> dict:
    """The code the user types at github.com/login/device, from whichever device they are holding."""
    global _flow
    if not _client_id():
        raise GitHubError("Browser sign-in isn't available in this build.")
    found = _sign_in_step("/login/device/code", {"client_id": _client_id(), "scope": SCOPES})
    if not found.get("device_code") or not found.get("user_code"):
        raise GitHubError("GitHub didn't start the sign-in. Try again.")
    wait = max(5, int(found.get("interval", 5)))
    _flow = {
        "id": secrets.token_urlsafe(18),
        "device_code": found["device_code"],
        "until": time.monotonic() + int(found.get("expires_in", 900)),
        "wait": wait,
        "next": time.monotonic() + wait,
    }
    return {"id": _flow["id"], "code": found["user_code"], "url": f"{WEB}/login/device", "wait": wait}


def poll_code(flow_id: str) -> dict:
    global _flow
    flow = _flow
    if not flow or not secrets.compare_digest(flow["id"], flow_id):
        raise GitHubError("The sign-in was cancelled. Start again.", 404)
    now = time.monotonic()
    if now >= flow["until"]:
        _flow = None
        raise GitHubError("The code has expired. Start again.")
    if now < flow["next"]:
        return {"pending": True, "wait": flow["wait"]}
    flow["next"] = now + flow["wait"]
    found = _sign_in_step(
        "/login/oauth/access_token",
        {
            "client_id": _client_id(),
            "device_code": flow["device_code"],
            "grant_type": "urn:ietf:params:oauth:grant-type:device_code",
        },
    )
    if found.get("access_token"):
        _flow = None
        return {"pending": False, **_save("code", found["access_token"], _kept(found))}
    if found.get("error") == "slow_down":
        flow["wait"] += 5
        flow["next"] = now + flow["wait"]
    elif found.get("error") != "authorization_pending":
        _flow = None
        refused = found.get("error") == "access_denied"
        raise GitHubError("You cancelled the sign-in on GitHub." if refused else "GitHub ended the sign-in. Start again.")
    return {"pending": True, "wait": flow["wait"]}


def git_env() -> dict:
    """Signs git in to github.com and nowhere else. Through the environment, so it isn't in the command line."""
    try:
        bearer = token()
    except GitHubError:
        bearer = None
    if not bearer:
        return {}
    basic = base64.b64encode(f"x-access-token:{bearer}".encode()).decode()
    return {
        "GIT_CONFIG_COUNT": "1",
        "GIT_CONFIG_KEY_0": f"http.{WEB}/.extraheader",
        "GIT_CONFIG_VALUE_0": f"AUTHORIZATION: basic {basic}",
    }


def identity() -> Optional[tuple[str, str]]:
    """A name and address for commits that shows no private address."""
    saved = _saved()
    if saved is None:
        return None
    return saved["login"], f"{saved['id']}+{saved['login']}@users.noreply.{HOST}"


def repositories(query: str = "", limit: int = 30) -> list[dict]:
    found = request("GET", "/user/repos", params = {"sort": "pushed", "per_page": 100})
    wanted = query.casefold().strip()
    return [
        {
            "name": repo["full_name"],
            "description": repo.get("description") or "",
            "private": bool(repo.get("private")),
            "branch": repo.get("default_branch") or "main",
            "pushed": repo.get("pushed_at"),
        }
        for repo in found
        if wanted in repo["full_name"].casefold()
    ][:limit]


def create_repository(name: str, private: bool = True, description: str = "") -> dict:
    owner, _, short = name.rpartition("/")
    saved = _saved()
    if saved is None:
        raise GitHubError(NOT_CONNECTED)
    if not FULL_NAME.match(f"{owner or saved['login']}/{short}"):
        raise GitHubError("A repository name can use letters, digits, dots, dashes and underscores.")
    mine = not owner or owner.casefold() == saved["login"].casefold()
    path = "/user/repos" if mine else f"/orgs/{owner}/repos"
    made = request("POST", path, json = {"name": short, "private": private, "description": description[:350]})
    return {"name": made["full_name"], "url": made["html_url"], "private": bool(made.get("private"))}


def copies_folder() -> str:
    """Where copied repositories go. The app picks it, so a page can't have one written anywhere else."""
    return os.path.join(os.path.expanduser("~"), "Taude")


def clone(name: str) -> str:
    """A copy of one repository in its own new folder."""
    from core import project_git

    if not FULL_NAME.match(name):
        raise GitHubError("Choose a repository first.")
    short = name.partition("/")[2]
    if not short.strip("."):
        raise GitHubError("Choose a repository first.")
    try:
        os.makedirs(copies_folder(), exist_ok = True)
    except OSError:
        raise GitHubError(f"The folder {copies_folder()} can't be created.") from None
    target = os.path.join(os.path.realpath(copies_folder()), short)
    if os.path.lexists(target):
        raise GitHubError(f"A copy already exists in {target}. Open that folder instead.")
    project_git.clone(f"{WEB}/{name}.git", target)
    return target
