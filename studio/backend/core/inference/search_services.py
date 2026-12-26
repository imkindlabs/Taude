# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The search service picked in Settings > Web search.

"free" is the built-in search in ``tools._web_search`` and needs no key. The others are one HTTP call
each, answering with the ``title``/``href``/``body`` rows the built-in search uses. Keys stay in the
encrypted credential store; they are never returned, logged, or sent anywhere but their own service."""

import json
import time
import urllib.parse
from typing import Optional

from storage import credential_secrets, studio_db

SETTING = "webSearch"
KEY_KIND = "web_search_api_key"
FREE = "free"
NAMES = {"tavily": "Tavily", "exa": "Exa", "brave": "Brave Search", "searxng": "SearXNG", FREE: "Free search"}
KEYED = ("tavily", "exa", "brave")
SERVICES = (FREE, *KEYED, "searxng")

_MAX_RESULTS = 20
_MAX_BODY_BYTES = 4 * 1024 * 1024
_CONNECT_TIMEOUT_S = 8.0


class SearchServiceError(RuntimeError):
    """Its message is shown to the user and the model, so it never carries a key or a raw response."""


def settings() -> dict:
    saved = studio_db.get_app_setting(SETTING, None)
    saved = saved if isinstance(saved, dict) else {}
    service = saved.get("service")
    return {
        "service": service if service in SERVICES else FREE,
        "fallback": saved.get("fallback") is not False,
        "searxng_url": saved.get("searxng_url") if isinstance(saved.get("searxng_url"), str) else "",
    }


def save_settings(**changes) -> None:
    studio_db.upsert_app_settings({SETTING: {**settings(), **changes}}, read_back = False)


def clean_searxng_url(value: str) -> str:
    """The address the user typed, as ``http(s)://host[:port][/path]``; ValueError when it is not one."""
    text = value.strip()
    if text and "://" not in text:
        text = "http://" + text
    parts = urllib.parse.urlsplit(text)
    try:
        parts.port
    except ValueError:
        raise ValueError("That port is not valid.") from None
    if parts.scheme not in ("http", "https") or not parts.hostname:
        raise ValueError("Enter the address of your SearXNG, such as http://localhost:8080.")
    if parts.username or parts.password:
        raise ValueError("Leave the user name and password out of the address.")
    path = parts.path.rstrip("/").removesuffix("/search")
    return urllib.parse.urlunsplit((parts.scheme, parts.netloc, path, "", ""))


def key_saved(service: str) -> bool:
    return credential_secrets.has_secret(KEY_KIND, service)


def save_key(service: str, key: str) -> None:
    if service not in KEYED:
        raise ValueError("This service has no key.")
    credential_secrets.upsert_secret(KEY_KIND, service, key)


def delete_key(service: str) -> None:
    credential_secrets.delete_secret(KEY_KIND, service)


def _request(service: str, query: str, count: int, website_policy, key: str, base: str) -> tuple:
    from .web_access_policy import normalize_website_policy, scope_search_query

    if service in ("tavily", "exa"):
        # These two take the allowed and blocked sites themselves; the others read site: in the query.
        policy = normalize_website_policy(website_policy)
        allowed, blocked = policy["allowedDomains"], policy["blockedDomains"]
        if service == "tavily":
            body = {"query": query, "max_results": count}
            if allowed:
                body["include_domains"] = allowed[:300]
            if blocked:
                body["exclude_domains"] = blocked[:150]
            return "POST", "https://api.tavily.com/search", {"Authorization": f"Bearer {key}"}, None, body
        body = {"query": query, "numResults": count, "contents": {"highlights": True}}
        if allowed:
            body["includeDomains"] = allowed[:1200]
        elif blocked:
            body["excludeDomains"] = blocked[:1200]
        return "POST", "https://api.exa.ai/search", {"x-api-key": key}, None, body
    scoped = scope_search_query(query, website_policy)
    if service == "brave":
        url = "https://api.search.brave.com/res/v1/web/search"
        params = {"q": scoped, "count": count, "text_decorations": "false"}
        return "GET", url, {"X-Subscription-Token": key}, params, None
    return "GET", f"{base}/search", {}, {"q": scoped, "format": "json"}, None


def _rows(service: str, payload) -> list:
    payload = payload if isinstance(payload, dict) else {}
    if service == "brave":
        web = payload.get("web")
        found = web.get("results") if isinstance(web, dict) else None
    else:
        found = payload.get("results")
    rows = []
    for item in found if isinstance(found, list) else []:
        if not isinstance(item, dict) or not isinstance(item.get("url"), str):
            continue
        if service == "exa":
            highlights = item.get("highlights")
            body = " … ".join(str(part) for part in highlights) if isinstance(highlights, list) else ""
        else:
            body = item.get("description" if service == "brave" else "content")
        rows.append({"title": item.get("title") or item["url"], "href": item["url"], "body": body or ""})
    return rows


def _refusal(service: str, status: int) -> str:
    name = NAMES[service]
    if service == "searxng":
        # It answers 403, or a web page, while JSON is not among its formats, which is its default.
        if status in (200, 403):
            return (
                "Your SearXNG is not set up to answer apps. In its settings.yml, under "
                "search > formats, add json, then restart it."
            )
        if status == 429:
            return "Your SearXNG is limiting requests. Turn its limiter off or wait a moment."
        return f"Your SearXNG answered with error {status}. Check its address."
    # Brave says 422 for a key it does not know.
    if status in (401, 403) or (service == "brave" and status == 422):
        return f"{name} did not accept the key. Check it in Settings > Web search."
    if status in (402, 429, 432, 433):
        return f"{name} says its limit is reached. Wait, or check your plan with them."
    return f"{name} answered with error {status}."


def search(
    service: str,
    query: str,
    max_results: int,
    timeout: Optional[float],
    website_policy = None,
    *,
    key: Optional[str] = None,
    searxng_url: Optional[str] = None,
) -> list:
    """``key`` and ``searxng_url`` stand in for the saved ones, for trying them before saving."""
    import httpx

    name = NAMES[service]
    if service in KEYED:
        key = key or credential_secrets.get_secret(KEY_KIND, service)
        if not key:
            raise SearchServiceError(f"{name} needs a key. Add it in Settings > Web search.")
    base = searxng_url or settings()["searxng_url"]
    if service == "searxng" and not base:
        raise SearchServiceError("SearXNG needs its address. Add it in Settings > Web search.")
    method, url, headers, params, body = _request(
        service, query, max(1, min(max_results, _MAX_RESULTS)), website_policy, key or "", base
    )
    limit = min(timeout or 30.0, 30.0)
    deadline = time.monotonic() + limit
    raw = bytearray()
    try:
        # No redirects: a key must not follow one to another host.
        with httpx.Client(
            timeout = httpx.Timeout(limit, connect = min(limit, _CONNECT_TIMEOUT_S)),
            follow_redirects = False,
        ) as client:
            with client.stream(
                method, url, headers = {"Accept": "application/json", **headers}, params = params, json = body
            ) as response:
                if response.status_code != 200:
                    raise SearchServiceError(_refusal(service, response.status_code))
                for chunk in response.iter_bytes():
                    raw += chunk
                    if len(raw) > _MAX_BODY_BYTES:
                        raise SearchServiceError(f"{name} sent back far too much.")
                    if time.monotonic() > deadline:
                        raise SearchServiceError(f"{name} took too long to answer.")
    except httpx.TimeoutException:
        raise SearchServiceError(f"{name} took too long to answer.") from None
    except (httpx.HTTPError, httpx.InvalidURL, UnicodeError):
        where = f" at {base}" if service == "searxng" else ""
        raise SearchServiceError(f"{name} could not be reached{where}.") from None
    try:
        return _rows(service, json.loads(raw))
    except ValueError:
        raise SearchServiceError(
            _refusal(service, 200) if service == "searxng" else f"{name} sent an answer that could not be read."
        ) from None
