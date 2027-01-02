# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Saved messages in the small shape a phone draws: long tool results are cut, pictures are links."""

from __future__ import annotations

import hashlib
import json
import re
from typing import Any, Optional
from urllib.parse import quote

from core.inference.model_ids import display_model_name
from core.inference.task_list import TOOL_NAME as TODO_TOOL, read_result as read_todos
from core.linked_devices.folding import RunFold, split_thinking

RESULT_CHARS = 6_000
ARGS_CHARS = 12_000
TEXT_CHARS = 400_000

# The block around passages picked from a reply (document-annotations.ts).
QUOTES_TAG = "document_annotations"


def _cut(text: str, limit: int) -> tuple[str, bool]:
    """Long results keep their start and their end: commands fail at the end."""
    if len(text) <= limit:
        return text, False
    head = limit * 2 // 3
    return f"{text[:head]}\n…\n{text[-(limit - head):]}", True


def separate_titles(text: str) -> str:
    """Titles of thoughts that some services join without a break get a line each (thought-titles.ts)."""
    if not text.startswith("**"):
        return text
    blocks = re.split(r"\n{2,}", re.sub(r"(?<=[^\s*])\*{4}(?=[^\s*])", "**\n\n**", text))
    return "\n\n".join(
        block
        for at, block in enumerate(blocks)
        if at == 0 or block != blocks[at - 1] or not re.fullmatch(r"\*\*[^*]+\*\*", block)
    )


def _args(part: dict) -> tuple[dict, bool]:
    args = part.get("args")
    if not isinstance(args, dict):
        try:
            args = json.loads(part.get("argsText") or "{}")
        except ValueError:
            args = {}
    if not isinstance(args, dict):
        args = {}
    out, was_cut = {}, False
    for key, value in args.items():
        if isinstance(value, str):
            value, cut = _cut(value, ARGS_CHARS)
            was_cut = was_cut or cut
        elif len(json.dumps(value, ensure_ascii = False, default = str)) > ARGS_CHARS:
            value, was_cut = "…", True
        out[key] = value
    return out, was_cut


def _result(result: Any) -> tuple[Optional[str], list[dict]]:
    if result is None:
        return None, []
    if isinstance(result, str):
        return result, []
    if isinstance(result, dict):
        pictures = [
            {"src": str(i.get("url") or i.get("image") or ""), "title": str(i.get("title") or "")}
            for i in (result.get("webImages") or [])
            if isinstance(i, dict)
        ]
        # What a company's model drew comes with its data, which is no text to read.
        text = str(result.get("prompt") or "") if "image_b64" in result else result.get("text")
        if isinstance(text, str):
            return text, [p for p in pictures if p["src"]]
    return json.dumps(result, ensure_ascii = False, default = str), []


# The tools that write files. Their result names them, in a list of its own or on the last lines of its text.
_MAKERS = ("python", "terminal", "edit_file", "generate_image", "generate_video")
_LISTS = (("files", "__FILES__:"), ("images", "__IMAGES__:"))
_PLAIN_SESSION = re.compile(r"[A-Za-z0-9_-]{1,64}")
_MOST_FILES = 24


def _with_lists(tool: str, result: Any) -> Any:
    """The result as the window keeps it, also when no window was there to take the lists out of its text."""
    if tool not in _MAKERS or not isinstance(result, str):
        return result
    from core.inference.tools import _split_ui_envelope

    text, rest = _split_ui_envelope(result)
    lists = {}
    for line in rest.splitlines():
        for key, mark in _LISTS:
            if line.startswith(mark):
                try:
                    lists[key] = json.loads(line[len(mark) :])
                except ValueError:
                    return result
    return {"text": text, **lists} if lists else result


def _session_of(thread_id: str) -> str:
    """Whose folder the tools of a chat write to: the project's, or the chat's own."""
    from core.inference.tools import project_session_id
    from storage import studio_db

    project = (studio_db.get_chat_thread(thread_id) or {}).get("projectId")
    return project_session_id(project) if project else thread_id


def _made(part: dict, result: Any, thread_id: str) -> tuple[list[dict], list[dict]]:
    """The pictures and the other files a step left behind, each with the address it can be had from."""
    if part.get("toolName") not in _MAKERS or not isinstance(result, dict):
        return [], []
    images = [name for name in result.get("images") or [] if isinstance(name, str)]
    files = [f for f in result.get("files") or [] if isinstance(f, dict) and isinstance(f.get("name"), str)]
    if not images and not files:
        return [], []
    session = result.get("sessionId") or _session_of(thread_id)
    if not isinstance(session, str) or not _PLAIN_SESSION.fullmatch(session):
        return [], []

    def shown(name: str) -> dict:
        return {"src": f"/api/inference/sandbox/{session}/{quote(name)}", "title": name.rpartition("/")[2]}

    def open_to_phones(name: str) -> bool:
        return not any(step.startswith(".") for step in name.split("/")) and ".." not in name

    # A later step may write the same picture anew, and the phone keeps what it fetched.
    version = hashlib.sha256(f"{part.get('toolCallId')}{images}{files}".encode()).hexdigest()[:8]
    pictures = [{**one, "src": f"{one['src']}?v={version}"} for one in map(shown, filter(open_to_phones, images))]
    others = [
        {**shown(f["name"]), **({"size": f["size"]} if isinstance(f.get("size"), int) else {})}
        for f in files
        if f["name"] not in images and open_to_phones(f["name"])
    ]
    return pictures[:_MOST_FILES], others[:_MOST_FILES]


_DRAWABLE = ("image/png", "image/jpeg", "image/webp", "image/gif")


def _seen(part: dict) -> list[tuple[str, str]]:
    """The pictures the model looked at in this step, each as (name, data URL). They are kept in the chat itself."""
    result = part.get("result")
    if not isinstance(result, dict):
        return []
    images = result.get("images")
    if isinstance(result.get("image_b64"), str):
        images = [{"data": result["image_b64"], "mimeType": result.get("image_mime") or "image/png"}]
    out = []
    for i, image in enumerate(images if isinstance(images, list) else []):
        if not isinstance(image, dict) or image.get("mimeType") not in _DRAWABLE:
            continue
        data = image.get("data")
        if not isinstance(data, str) or not data:
            continue
        # A growing answer is drawn many times a second, so megabytes are not read through each time.
        middle = len(data) // 2
        what = f"{part.get('toolCallId')}/{i}/{len(data)}/{data[middle : middle + 256]}"
        out.append((hashlib.sha256(what.encode()).hexdigest()[:24], f"data:{image['mimeType']};base64,{data}"))
    return out


def _seen_links(part: dict, thread_id: str, message_id: str) -> list[dict]:
    path = (part.get("args") or {}).get("path") if isinstance(part.get("args"), dict) else None
    title = re.split(r"[\\/]", path)[-1] if isinstance(path, str) else ""
    return [
        {"src": f"/api/linked/threads/{thread_id}/messages/{message_id}/pictures/{name}", "title": title}
        for name, _data in _seen(part)
    ]


def _tool(part: dict, running: bool, message: dict) -> dict:
    thread_id = message["threadId"]
    args, cut_args = _args(part)
    result = _with_lists(str(part.get("toolName")), part.get("result"))
    text, pictures = _result(result)
    if part.get("toolName") == TODO_TOOL and (todos := read_todos(text or "")):
        # A step onwards is only "next" in the call; what the list is now stands in the result.
        args = {**args, "todos": todos}
    drawn, files = _made(part, result, thread_id)
    pictures += [*drawn, *_seen_links(part, thread_id, message["id"])]
    provenance = part.get("provenance") if isinstance(part.get("provenance"), dict) else {}
    outcome = provenance.get("approval_outcome")
    view: dict = {
        "t": "tool",
        "id": str(part.get("toolCallId") or ""),
        "name": str(part.get("toolName") or "tool"),
        "args": args,
    }
    if text is None and isinstance(part.get("live"), str):
        text = part["live"]
        view["live"] = True
    if text is not None:
        view["out"], cut = _cut(text, RESULT_CHARS)
        if cut or cut_args:
            view["cut"] = True
    if pictures:
        view["pictures"] = pictures[:_MOST_FILES if drawn else 12]
    if files:
        view["files"] = files
    if outcome:
        # Stopped, too late or nobody there: the step did not run, but no person said no to it.
        view["state"] = "denied" if outcome == "denied" else "skipped"
    elif part.get("toolApprovalId") and part.get("result") is None:
        # The id goes as soon as somebody allows it, so an ended answer that still has one never ran it.
        view["state"] = "ask" if running else "skipped"
        if running:
            view["ask"] = part["toolApprovalId"]
            if isinstance(part.get("sandboxPaths"), dict):
                view["paths"] = part["sandboxPaths"]
    elif part.get("result") is None:
        view["state"] = "run" if running else "stopped"
    elif _HELD_BACK.match(text or ""):
        view["state"] = "skipped"
    else:
        view["state"] = "failed" if part.get("isError") is True or _failed(view["name"], text or "") else "done"
    return view


# The same as in the desktop app's activity.ts, so both tell of the same steps that they failed.
_RUN_TOOLS = {"python", "code_execution", "terminal"}
# What a program printed may say "Error: 0.02" and mean no harm: for these only the app's own wordings count.
_RUN_FAILED = re.compile(
    r"\A(?:Exit code -?\d+:|Not run: commands only|Execution error:|Blocked command\(s\) for safety:|Error: (?:unsafe code detected|the (?:code|command)\b))"
    r"|(?:\A|\n)Execution timed out after \d+ seconds\.\s*\Z"
)
# Plan only was on, or the call was one too many: it never ran, and its answer says why.
_HELD_BACK = re.compile(r"\s*(?:Not run: Plan only is on|\w+ did not (?:run|execute|show) this\b)")
_FAILED = ("Error:", "Search failed", "Execution error:", "Blocked:", "Failed to fetch", "Failed to resolve", "No query provided")


def _failed(tool: str, text: str) -> bool:
    text = text.lstrip()
    return bool(_RUN_FAILED.search(text)) if tool in _RUN_TOOLS else text.startswith(_FAILED)


def picture_name(data: str) -> str:
    return hashlib.sha256(data.encode("utf-8")).hexdigest()[:24]


def _picture(value: Any, thread_id: str, message_id: str) -> Optional[dict]:
    if not isinstance(value, str) or not value:
        return None
    if value.startswith("data:"):
        link = f"/api/linked/threads/{thread_id}/messages/{message_id}/pictures/{picture_name(value)}"
        return {"t": "image", "src": link}
    return {"t": "image", "src": value}


def _passages(attachment: Any) -> Optional[list[dict]]:
    """The picked passages in the block Chat attaches for them; None for any other attachment."""
    if not isinstance(attachment, dict):
        return None
    content = attachment.get("content")
    text = next(
        (str(p.get("text") or "") for p in content if isinstance(p, dict) and p.get("type") == "text"), ""
    ) if isinstance(content, list) else ""
    if not text.startswith(f'<{QUOTES_TAG} file="'):
        return None
    start, end = text.find("\n["), text.rfind("]")
    try:
        items = json.loads(text[start + 1 : end + 1]) if 0 <= start < end else []
    except ValueError:
        items = []
    return [
        {"text": item["selection"], "note": str(item.get("request") or "")}
        for item in items
        if isinstance(item, dict) and isinstance(item.get("selection"), str)
    ]


# Marks the note among what a message can carry.
REWIND = "rewind"


def rewind_note(message: dict) -> Optional[str]:
    """What a message sent after a rewind says about files that kept their changes, for the model alone.
    The interface writes and reads the same thing: rewind-note.ts."""
    note = (message.get("metadata") or {}).get("quote")
    if isinstance(note, dict) and note.get("messageId") == REWIND and isinstance(note.get("text"), str):
        return note["text"]
    return None


def is_file(attachment: dict) -> bool:
    """Neither a picture nor picked passages, which the phone shows in their own way."""
    content = attachment.get("content")
    pictured = any(isinstance(p, dict) and p.get("type") == "image" for p in (content if isinstance(content, list) else []))
    return not pictured and _passages(attachment) is None


def _attachments(message: dict) -> list[dict]:
    parts = []
    for attachment in message.get("attachments") or []:
        if not isinstance(attachment, dict) or _passages(attachment) is not None:
            continue
        pictures = [
            p
            for p in (attachment.get("content") or [])
            if isinstance(p, dict) and p.get("type") == "image"
        ]
        name = str(attachment.get("name") or "")
        if pictures:
            for part in pictures:
                view = _picture(part.get("image"), message["threadId"], message["id"])
                if view:
                    parts.append({**view, "name": name})
            continue
        size = attachment.get("size")
        parts.append(
            {
                "t": "file",
                "name": name or "File",
                "kind": str(attachment.get("contentType") or attachment.get("type") or ""),
                **({"size": size} if isinstance(size, int) else {}),
            }
        )
    return parts


def _parts(message: dict, running: bool) -> list[dict]:
    content = message.get("content")
    if isinstance(content, str):
        content = [{"type": "text", "text": content}]
    out: list[dict] = []
    for part in split_thinking([p for p in content or [] if isinstance(p, dict)]):
        kind = part.get("type")
        if kind == "text" and str(part.get("text") or "").strip():
            out.append({"t": "text", "x": str(part["text"])[:TEXT_CHARS]})
        elif kind == "reasoning" and str(part.get("text") or "").strip():
            out.append({"t": "think", "x": separate_titles(str(part["text"]).strip())[:TEXT_CHARS]})
        elif kind == "tool-call":
            out.append(_tool(part, running, message))
        elif kind == "image":
            view = _picture(part.get("image"), message["threadId"], message["id"])
            if view:
                out.append(view)
        elif kind == "source" and part.get("url"):
            out.append(
                {"t": "source", "url": str(part["url"]), "title": str(part.get("title") or "")}
            )
    if out and running and out[-1]["t"] == "think":
        out[-1]["open"] = True
    return out


def _details(metadata: dict, fold: Optional[RunFold], running: bool) -> dict:
    if running:
        # The numbers change with every word; the phone counts for itself until they are final.
        name = fold.model if fold is not None else None
        return {"model": display_model_name(name)} if name else {}
    details = metadata.get("responseDetails")
    details = details if isinstance(details, dict) else {}
    timing = metadata.get("timing") if isinstance(metadata.get("timing"), dict) else {}
    server = metadata.get("serverTimings")
    server = server if isinstance(server, dict) else {}
    usage = metadata.get("contextUsage") if isinstance(metadata.get("contextUsage"), dict) else {}
    out: dict = {
        "model": details.get("modelLabel") or display_model_name(details.get("modelId")),
        "provider": details.get("providerName"),
        "ms": details.get("durationMs") or timing.get("totalStreamTime"),
        "tps": timing.get("tokensPerSecond") or server.get("predicted_per_second"),
        "tokens": timing.get("tokenCount") or usage.get("completionTokens"),
        "thought": metadata.get("reasoningDuration"),
        # How much of the model's memory for this chat is in use after it.
        "used": usage.get("contextTokens") or usage.get("totalTokens"),
    }
    incomplete = metadata.get("incomplete")
    if isinstance(incomplete, dict) and incomplete.get("reason"):
        out["incomplete"] = str(incomplete["reason"])
    if fold is not None:
        timings, used = fold.timings or {}, fold.usage or {}
        out["model"] = out["model"] or display_model_name(fold.model)
        out["tps"] = out["tps"] or timings.get("predicted_per_second")
        out["tokens"] = out["tokens"] or used.get("completion_tokens")
        if fold.started_at and fold.last_at:
            out["ms"] = out["ms"] or fold.last_at - fold.started_at
        if fold.reasoning_durations:
            out["thought"] = out["thought"] or sum(fold.reasoning_durations)
        if fold.error:
            out["error"] = fold.error[:600]
        # A model server of one's own says no more than its totals.
        size = (fold.context or {}).get("context_tokens") or used.get("context_tokens")
        out["used"] = size or out["used"] or used.get("total_tokens")
    return {key: value for key, value in out.items() if value not in (None, "")}


# Reading less than this is over before anyone could see it.
_WORTH_SHOWING_TOKENS = 1000


def _doing(progress: dict) -> Optional[dict]:
    """What happens before the next words come. While they come, the words say enough."""
    if progress.get("phase") == "compacting":
        return {"what": "sum"}
    total, done, known = (progress.get(k) or 0 for k in ("total", "processed", "cached"))
    if progress.get("phase") != "prefill" or total - known < _WORTH_SHOWING_TOKENS:
        return None
    # Counted without what the model still knew from before, or it would start in the middle.
    return {"what": "read", "share": max(0, min(100, 100 * (done - known) // (total - known)))}


def message_view(message: dict, *, fold: Optional[RunFold] = None, running: bool = False) -> dict:
    metadata = message.get("metadata") if isinstance(message.get("metadata"), dict) else {}
    body = _parts(message, running)
    if message.get("role") == "user":
        body = [*_attachments(message), *body]
    view = {
        "id": message["id"],
        "role": str(message.get("role") or ""),
        "at": int(message.get("createdAt") or 0),
        "parts": body,
    }
    details = _details(metadata, fold, running)
    if details:
        view["info"] = details
    quotes = [] if rewind_note(message) else metadata.get("quotes") or metadata.get("quote") or []
    quotes = [*(quotes if isinstance(quotes, list) else [quotes])]
    for attachment in message.get("attachments") or []:
        quotes += _passages(attachment) or []
    if quotes:
        view["quotes"] = quotes
    if metadata.get("spoken") is True:
        view["spoken"] = True
    if metadata.get("auto"):
        view["auto"] = metadata["auto"]
    if running:
        view["running"] = True
        if fold is not None and fold.status:
            view["status"] = fold.status
        doing = _doing(fold.progress) if fold is not None and fold.progress else None
        if doing:
            view["doing"] = doing
    elif metadata.get("generationStatus") == "failed":
        view["failed"] = True
    return view


def find_picture(message: dict, name: str) -> Optional[str]:
    """The data URL a picture link stands for."""
    pools = [message.get("content")]
    pools += [
        a.get("content") for a in message.get("attachments") or [] if isinstance(a, dict)
    ]
    for pool in pools:
        for part in pool if isinstance(pool, list) else []:
            data = part.get("image") if isinstance(part, dict) else None
            if isinstance(data, str) and data.startswith("data:") and picture_name(data) == name:
                return data
            if isinstance(part, dict) and part.get("type") == "tool-call":
                for its_name, data in _seen(part):
                    if its_name == name:
                        return data
    return None


def small_picture(raw: bytes, longest: int) -> Optional[bytes]:
    """The same picture small enough for a row of them on the road, or None when it is small already."""
    import io

    from core.inference.mcp_images import MAX_IMAGE_PIXELS
    from PIL import Image, ImageOps

    try:
        with Image.open(io.BytesIO(raw)) as image:
            if max(image.size) <= longest or image.width * image.height > MAX_IMAGE_PIXELS:
                return None
            image.draft("RGB", (longest, longest))
            image = ImageOps.exif_transpose(image)
            image.thumbnail((longest, longest))
            out = io.BytesIO()
            image.convert("RGBA" if "A" in image.getbands() or image.mode == "P" else "RGB").save(out, "WEBP", quality = 82)
    except (OSError, ValueError, SyntaxError, Image.DecompressionBombError):
        return None
    return out.getvalue()


def changes(before: dict, after: dict) -> list[dict]:
    """The smallest ops that turn one view of a message into the next: growing text is only added to."""
    if before == after:
        return []
    rest_before = {k: v for k, v in before.items() if k not in ("parts", "doing")}
    rest_after = {k: v for k, v in after.items() if k not in ("parts", "doing")}
    old, new = before["parts"], after["parts"]
    if rest_before != rest_after or len(new) < len(old):
        return [{"op": "message", "message": after}]
    ops: list[dict] = []
    for index, part in enumerate(new):
        if index >= len(old):
            ops.append({"op": "part", "id": after["id"], "i": index, "part": part})
        elif part != old[index]:
            grown = _grown(old[index], part)
            ops.append(
                {"op": "add", "id": after["id"], "i": index, "x": grown}
                if grown
                else {"op": "part", "id": after["id"], "i": index, "part": part}
            )
    if before.get("doing") != after.get("doing"):
        ops.append({"op": "doing", "id": after["id"], "doing": after.get("doing")})
    return ops


def _grown(old: dict, new: dict) -> Optional[str]:
    if new.get("t") not in ("text", "think") or old.get("t") != new.get("t"):
        return None
    if {k: v for k, v in old.items() if k != "x"} != {k: v for k, v in new.items() if k != "x"}:
        return None
    return new["x"][len(old["x"]) :] if new["x"].startswith(old["x"]) else None
