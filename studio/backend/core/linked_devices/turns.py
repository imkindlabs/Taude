# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A whole chat turn from a few words: a device sends text, pictures and a choice or two, and this
computer adds everything an open Taude window would, from the same saved settings."""

from __future__ import annotations

import base64
import binascii
import json
import re
import time
import uuid
from collections.abc import Iterable
from typing import Annotated, Any, Literal, Optional

from pydantic import BaseModel, ConfigDict, Field

from core import github_account
from core.inference.tool_budget import DEFAULT_MAX_TOOL_CALLS_PER_MESSAGE, UNLIMITED_TOOL_CALLS
from core.linked_devices import efforts
from core.linked_devices.folding import with_folded
from core.linked_devices.view import QUOTES_TAG, REWIND, is_file, rewind_note

PICTURE_BYTES = 20 * 1024 * 1024
FILE_CHARS = 2_000_000
_PICTURE_TYPES = ("image/png", "image/jpeg", "image/webp", "image/gif")
_CODE_TOOLS = ("python", "terminal", "edit_file", "view_image")
# Chat makes and reads files, in the chat's own folder or the one picked for its project.
_FILE_TOOLS = ("python", "edit_file", "view_image")
_REPLAYED_PICTURE_TURNS = 4
# As Chat reads a skill called by its name (skill-tools.ts).
_SKILL_NAMED = re.compile(r"(?:^|\s)@([a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?)(?=$|\s|[.,;:!?)](?:$|\s))")


class TurnRefused(Exception):
    """A turn that cannot start, with a code the phone knows how to help with."""

    def __init__(self, code: str, message: str, status: int = 409) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status = status


class _Body(BaseModel):
    model_config = ConfigDict(extra = "forbid")


class Attached(_Body):
    name: str = Field(max_length = 300)
    type: str = Field(default = "", max_length = 200)
    # Base64 for a picture, plain text for anything else.
    data: Optional[str] = None
    text: Optional[str] = Field(default = None, max_length = FILE_CHARS)


class Quoted(_Body):
    text: str = Field(min_length = 1, max_length = 20_000)
    note: str = Field(default = "", max_length = 20_000)


Effort = Literal["off", "none", "minimal", "low", "medium", "high", "max", "xhigh"]
# No "full": giving a chat full access is done on the computer.
Mode = Literal["ask", "auto", "plan"]


class Turn(_Body):
    text: str = Field(default = "", max_length = 1_000_000)
    threadId: Optional[str] = Field(default = None, max_length = 256)
    projectId: Optional[str] = Field(default = None, max_length = 256)
    # The phone names both, so a turn sent twice over a bad line starts once.
    messageId: Annotated[str, Field(pattern = r"^[A-Za-z0-9_-]{8,64}$")]
    runId: Annotated[str, Field(pattern = r"^[A-Za-z0-9_-]{8,64}$")]
    attachments: list[Attached] = Field(default_factory = list, max_length = 20)
    quotes: list[Quoted] = Field(default_factory = list, max_length = 20)
    model: Optional[str] = Field(default = None, max_length = 1_000)
    effort: Optional[Effort] = None
    mode: Optional[Mode] = None
    search: Optional[bool] = None
    # Whether the model may make files. Code always may.
    files: Optional[bool] = None
    # The connected apps the model may use: just these, or none. Not said means as the chat has it.
    connectors: Optional[list[Annotated[str, Field(max_length = 256)]]] = Field(
        default = None, max_length = 200
    )
    # Answer this message again, or put a new one in its place.
    parentId: Optional[str] = Field(default = None, max_length = 256)
    # The message this one is a changed version of: its pictures, files and quotes go along.
    replaces: Optional[str] = Field(default = None, max_length = 256)
    # The message the chat was taken back to before this one was written: the files with it go along, but not its
    # pictures and quotes, which the phone has put back into its message box.
    rewound: Optional[str] = Field(default = None, max_length = 256)
    # What the model has to know about files that kept their changes, as rewind.py worded it.
    note: Optional[str] = Field(default = None, max_length = 8_000)
    # Wait for the answer that is being written, instead of being refused.
    wait: bool = False
    # A new chat that is never written down.
    private: bool = False
    # Said in a call, and the answer will be read aloud.
    spoken: bool = False


# Goes with the message and not in front of the chat: a changed beginning would make the model read all of it again.
SPOKEN = (
    "<voice_call>\nThis was said on a voice call and your answer is read aloud. Talk the way people speak: one to "
    "three short sentences, unless more is asked for. No headings, lists, tables, code, links or emoji.\n</voice_call>"
)


def chosen_settings(choice: Any) -> dict[str, Any]:
    """What a phone picked, as a chat keeps it. Nothing here can loosen the folder lock or give full access."""
    settings: dict[str, Any] = {}
    if choice.effort is not None:
        off = choice.effort in ("off", "none")
        settings["reasoningEnabled"] = not off
        if not off:
            settings["reasoningEffort"] = choice.effort
    if choice.mode is not None:
        settings["permissionMode"] = choice.mode
        settings["fullAccess"] = False
    if choice.search is not None:
        settings["toolsEnabled"] = choice.search
    if choice.files is not None:
        settings["codeToolsEnabled"] = choice.files
    if choice.connectors is not None:
        settings["mcpEnabledForChat"] = bool(choice.connectors)
        settings["mcpChatServerIds"] = list(dict.fromkeys(choice.connectors))
    return settings


def check_connectors(wanted: Optional[list[str]], settings: dict, level: str) -> None:
    """Any phone may switch an app off. One that isn't trusted with everything may not add one."""
    if not wanted or level == "full":
        return
    now = settings.get("mcpChatServerIds")
    if settings.get("mcpEnabledForChat") and (now is None or set(wanted) <= set(now)):
        return
    raise TurnRefused("not_allowed", "This phone doesn't have permission to turn on connectors.", 403)


def now_ms() -> int:
    return int(time.time() * 1000)


def title_from(text: str) -> str:
    line = next((part.strip() for part in text.splitlines() if part.strip()), "")
    line = re.sub(r"[*_`#>]+", "", line).strip()
    if len(line) <= 60:
        return line or "New chat"
    return line[:60].rsplit(" ", 1)[0].rstrip(",.;:") + "…"


def quotes_text(quotes: list[Quoted]) -> str:
    """The block Chat writes for passages picked from a reply (document-annotations.ts)."""
    items = [{"selection": quote.text, "request": quote.note} for quote in quotes]
    listed = json.dumps(items, ensure_ascii = False, indent = 2)
    listed = re.sub(rf"<(?=[\s/]*{QUOTES_TAG})", r"\\u003c", listed, flags = re.IGNORECASE)
    return "\n".join(
        (
            f'<{QUOTES_TAG} file="This chat" chat="true">',
            "The user selected passages from your earlier replies in this chat. A request is the "
            "user's comment on its selection; an empty request means the selection is context for "
            "the message that follows.",
            listed,
            f"</{QUOTES_TAG}>",
        )
    )


def _saved_attachments(turn: Turn) -> list[dict]:
    saved = []
    if turn.quotes:
        text = quotes_text(turn.quotes)
        saved.append(_document("annotations.txt", "text/plain", text))
    for item in turn.attachments:
        if item.data is None:
            text = item.text or ""
            body = f"<attachment name={item.name}>\n{text}\n</attachment>"
            saved.append(_document(item.name, item.type or "text/plain", body))
            continue
        if item.type not in _PICTURE_TYPES:
            raise TurnRefused("bad_picture", f"{item.name} isn't a supported image.", 415)
        try:
            size = len(base64.b64decode(item.data, validate = True))
        except (binascii.Error, ValueError):
            raise TurnRefused("bad_picture", f"{item.name} wasn't transferred completely. Try again.", 400) from None
        if size > PICTURE_BYTES:
            raise TurnRefused("big_picture", f"{item.name} is larger than 20 MB.", 413)
        saved.append(
            {
                "id": str(uuid.uuid4()),
                "type": "image",
                "name": item.name,
                "contentType": item.type,
                "content": [{"type": "image", "image": f"data:{item.type};base64,{item.data}"}],
                "status": {"type": "complete"},
            }
        )
    return saved


def _document(name: str, kind: str, text: str) -> dict:
    return {
        "id": str(uuid.uuid4()),
        "type": "document",
        "name": name,
        "contentType": kind,
        "content": [{"type": "text", "text": text}],
        "status": {"type": "complete"},
    }


def save_user_message(turn: Turn, marks: Optional[dict] = None) -> tuple[dict, dict]:
    """The chat (made when this is its first message) and the saved message. ``marks`` says where one came from
    that no device sent."""
    from core.scheduled_tasks.scheduler import _shown_branch
    from storage import studio_db

    text = turn.text.strip()
    attachments = _saved_attachments(turn)
    if not text and not attachments:
        raise TurnRefused("empty", "The message is empty.", 400)
    now = now_ms()
    thread = studio_db.get_chat_thread(turn.threadId) if turn.threadId else None
    if turn.threadId and thread is None:
        raise TurnRefused("no_chat", "This chat was deleted on the computer.", 404)
    if thread is None:
        if turn.projectId and studio_db.get_chat_project(turn.projectId) is None:
            raise TurnRefused("no_project", "This project was deleted on the computer.", 404)
        first = turn.attachments[0].name if turn.attachments else "New chat"
        thread = studio_db.upsert_chat_thread(
            {
                "id": str(uuid.uuid5(uuid.NAMESPACE_OID, f"bleep:{turn.messageId}")),
                "title": title_from(text or first),
                "modelType": "base",
                "modelId": turn.model or "",
                "projectId": turn.projectId,
                "archived": False,
                "createdAt": now,
                "updatedAt": now,
            }
        )
        # Kept with the chat, or its second message would no longer know what the first was sent with.
        if chosen := chosen_settings(turn):
            thread = keep_settings(thread["id"], chosen) or thread
    messages = studio_db.list_chat_messages(thread["id"])
    known = {message["id"]: message for message in messages}
    if turn.messageId in known:
        return thread, known[turn.messageId]
    if turn.parentId is not None:
        if turn.parentId and turn.parentId not in known:
            raise TurnRefused("no_message", "This message no longer exists.", 404)
        parent = turn.parentId or None
    else:
        branch = _shown_branch(messages)
        parent = branch[-1]["id"] if branch else None
    older = known.get(turn.replaces or turn.rewound or "")
    if older is not None and older.get("role") == "user":
        kept = [a for a in older.get("attachments") or [] if isinstance(a, dict)]
        if not turn.replaces:
            kept = [a for a in kept if is_file(a)]
        attachments = [*({**a, "id": str(uuid.uuid4())} for a in kept), *attachments]
    newest = max((int(m.get("createdAt") or 0) for m in messages), default = 0)
    message = studio_db.upsert_chat_message(
        {
            "id": turn.messageId,
            "threadId": thread["id"],
            "parentId": parent,
            "role": "user",
            "content": [{"type": "text", "text": text}] if text else [],
            "attachments": attachments,
            "metadata": {
                **(marks or {"device": True}),
                **({"spoken": True} if turn.spoken else {}),
                **({"quote": {"messageId": REWIND, "text": turn.note}} if turn.note else {}),
            },
            # The order of a chat is by time, and a phone's turn is always the newest.
            "createdAt": max(now, newest + 1),
        }
    )
    return thread, message


def keep_settings(thread_id: str, settings: dict, patch: Optional[dict] = None) -> Optional[dict]:
    from routes.chat_history import _settings_write_from_patch
    from storage import studio_db

    write = _settings_write_from_patch({"settingsPatch": settings}) if settings else None
    studio_db.update_chat_thread(thread_id, patch or {}, settings_write = write)
    return studio_db.get_chat_thread(thread_id)


def _settings(thread: dict, model: Optional[str]) -> dict:
    """Saved settings the way Chat reads them: everywhere, then this model's, then this chat's."""
    from core.scheduled_tasks.scheduler import _remembered_model_entry
    from storage import studio_db

    saved = studio_db.list_chat_settings()
    merged = {k: v for k, v in saved.items() if v is not None and not isinstance(v, dict)}
    params = saved.get("inferenceParams")
    merged.update({k: v for k, v in (params or {}).items() if v is not None})
    if saved.get("rememberParamsPerModel") is not False:
        entry = _remembered_model_entry(saved.get("inferenceParamsByModel"), model)
        merged.update({k: v for k, v in (entry or {}).items() if v is not None})
    own = thread.get("settings")
    merged.update({k: v for k, v in (own if isinstance(own, dict) else {}).items() if v is not None})
    return merged


def _when_full(thread: dict, settings: dict, model: str, connection: Optional[dict] = None) -> dict:
    """What happens once a chat outgrows its model, chosen in the same order as in the desktop window."""
    from storage import studio_db

    mode = (connection or {}).get("compaction_mode")
    fields: dict[str, Any] = {"compaction_mode": mode} if mode in ("rolling", "checkpoint") else {}
    if settings.get("autoCompactEnabled") is False:
        # A connection never cuts by itself, so there is nothing to forbid.
        return fields if connection else {"context_overflow": "error"}
    fields["context_overflow"] = "truncate_oldest"
    own = thread.get("settings")
    by_model = studio_db.list_chat_settings().get("autoCompactPercentByModel")
    shares = [
        own.get("autoCompactPercent") if isinstance(own, dict) else None,
        by_model.get(thread.get("modelId") or model) if isinstance(by_model, dict) else None,
    ]
    if connection:
        shares += [
            (connection.get("auto_compact_percent_by_model") or {}).get(model),
            connection.get("auto_compact_percent"),
        ]
    shares.append(settings.get("autoCompactPercent"))
    share = next((s for s in shares if type(s) is int and 10 <= s <= 100), None)
    tokens = (connection or {}).get("auto_compact_tokens")
    if share is not None:
        fields["compaction_percent"] = share
    elif type(tokens) is int and tokens >= 1000:
        fields.update(compaction_threshold = tokens, compaction_uncapped = True)
    return fields


def _instructions(thread: dict, project: Optional[dict], settings: dict, timezone: str) -> str:
    from core.agents_md import agents_md_text
    from core.scheduled_tasks.scheduler import _resolve_prompt_variables
    from utils.device_sync_settings import get_client_preferences

    everywhere = get_client_preferences().get("globalSystemPrompt")
    everywhere = everywhere if isinstance(everywhere, dict) else {}
    clock = {"timezone": timezone}

    def filled(source: dict) -> str:
        prompt = source.get("systemPrompt")
        if not isinstance(prompt, str):
            return ""
        return _resolve_prompt_variables(
            prompt, source.get("systemVariables"), clock, now_ms()
        ).strip()

    agents = agents_md_text(project).strip()
    own = str(project.get("instructions") or "").strip() if project else ""
    parts = (
        f"<agents_md>\n{agents}\n</agents_md>" if agents else "",
        f"<project_instructions>\n{own}\n</project_instructions>" if own else "",
        filled(everywhere),
        filled(settings),
    )
    return "\n\n".join(part for part in parts if part)


def _pictures_of(message: dict) -> list[dict]:
    from core.inference.message_content import with_attachments

    content = with_attachments(message)
    return [
        {"type": "image_url", "image_url": {"url": part["image"]}}
        for part in (content if isinstance(content, list) else [])
        if isinstance(part, dict)
        and part.get("type") == "image"
        and isinstance(part.get("image"), str)
        and part["image"].startswith("data:")
    ]


def _looked_at(messages: list[dict]) -> dict[str, list[str]]:
    """The pictures the newest steps showed the model, by the step's id in a trace and as the model's server reads
    them. A model may name two steps of one answer alike, so there can be several for an id, in their order."""
    from core.inference.mcp_images import MAX_TOTAL_MODEL_IMAGES, SENTINEL, is_image_tool

    left = MAX_TOTAL_MODEL_IMAGES
    out: dict[str, list[str]] = {}
    for message in sorted(messages, key = lambda m: m.get("createdAt") or 0, reverse = True):
        content = message.get("content")
        for part in reversed(content if isinstance(content, list) else []):
            if not isinstance(part, dict) or not is_image_tool(str(part.get("toolName"))):
                continue
            result = part.get("result")
            images = result.get("images") if isinstance(result, dict) else None
            images = images if isinstance(images, list) and 0 < len(images) <= left else []
            left -= len(images)
            again = f"\n{SENTINEL}{json.dumps(images)}" if images else ""
            out.setdefault(f"{message['id']}:{part.get('toolCallId')}", []).insert(0, again)
    return out


def messages_for_model(
    thread: dict, project: Optional[dict], saved: list[dict], head_id: str, *,
    sees_pictures: bool, keep_thinking: bool,
) -> tuple[list[dict], bool]:
    """This branch as the model reads it, and whether earlier tool calls are part of it."""
    from core.coding_traces.session_to_trace import session_to_trace

    folded = with_folded(saved)
    trace = session_to_trace({**thread, "settings": None}, folded, project = None, head_id = head_id)
    seen = _looked_at(folded) if sees_pictures else {}
    pictures = {m["id"]: _pictures_of(m) for m in saved if m.get("role") == "user"}
    notes = {m["id"]: rewind_note(m) for m in saved if m.get("role") == "user"}
    pictured = [m.id for m in trace.messages if m.role == "user" and pictures.get(m.id)]
    shown = set(pictured[-_REPLAYED_PICTURE_TURNS:]) if sees_pictures else set()
    out: list[dict] = []
    used_tools = False
    for message in trace.messages:
        if message.role == "system":
            continue
        note = notes.get(message.id) if message.role == "user" else None
        words = f"{note}\n\n{message.text}" if note else message.text
        entry: dict[str, Any] = {"role": message.role, "content": words}
        if message.role == "user" and message.id in shown:
            text = [{"type": "text", "text": words}] if words.strip() else []
            entry["content"] = [*text, *pictures[message.id]]
        elif message.role == "tool":
            entry["tool_call_id"] = message.tool_call_id
            if seen.get(message.id):
                entry["content"] += seen[message.id].pop(0)
        elif message.role == "assistant":
            if message.tool_calls:
                used_tools = True
                entry["tool_calls"] = [
                    {
                        "id": call.id,
                        "type": "function",
                        "function": {
                            "name": call.name,
                            "arguments": json.dumps(call.arguments, ensure_ascii = False),
                        },
                    }
                    for call in message.tool_calls
                ]
            if keep_thinking and message.reasoning.strip():
                entry["reasoning_content"] = message.reasoning
        out.append(entry)
    return out, used_tools


def usable_skills(project: Optional[dict]) -> list[dict]:
    """The skills a chat in this project has, its folder's own ones included."""
    from core.inference.skills import enabled_skills, project_skills, project_skills_scope

    with project_skills_scope(project_skills(project) if project else None):
        return enabled_skills()


def _wants_skill_tools(
    code: bool, others: bool, project: Optional[dict], words: Iterable[str]
) -> list[str]:
    skills = usable_skills(project)
    if not skills:
        return []
    if code:
        return ["read_skill", "create_skill"]
    named = {skill["name"] for skill in skills if skill.get("user_invocable") is not False}
    # With everything else off a skill still works when it is called by its name.
    if named and (others or any(found in named for text in words for found in _SKILL_NAMED.findall(text))):
        return ["read_skill"]
    return []


def _call_limit(settings: dict, project: Optional[dict]) -> int:
    """As in the window (features/chat/utils/tool-call-limit.ts): a coding job goes on until it is done."""
    in_code = bool(project and project["side"] == "code")
    saved = settings.get("maxToolCallsInCode" if in_code else "maxToolCallsPerMessage")
    if isinstance(saved, int) and not isinstance(saved, bool):
        return saved
    return UNLIMITED_TOOL_CALLS if in_code else DEFAULT_MAX_TOOL_CALLS_PER_MESSAGE


def tool_fields(
    turn: Turn, thread: dict, project: Optional[dict], settings: dict, *, supports_tools: bool,
    full_access: bool, words: Iterable[str] = (), github: bool = False,
) -> dict:
    from core.inference.tools import project_session_id

    session = project_session_id(project["id"]) if project else thread["id"]
    code = bool(project and project["side"] == "code")
    apps, servers = _connectors(turn, project, settings)
    mode = turn.mode or settings.get("permissionMode") or "auto"
    if not code and (mode == "plan" or not (apps or (project or {}).get("workingFolder"))):
        # A choice made for Code counts where the model reaches something of the person's own, as in the window.
        mode = "auto"
    fields: dict[str, Any] = {
        "session_id": session,
        "sandbox_level": settings.get("sandboxLevel") or "high",
    }
    if full_access:
        fields.update(permission_mode = "full", bypass_permissions = True)
    else:
        fields["permission_mode"] = mode
        # "auto" and "off" leave this unset, as Chat does, so risky calls still ask.
        if mode in ("ask", "plan"):
            fields["confirm_tool_calls"] = mode == "ask"
    if not supports_tools:
        return {**fields, "enable_tools": False}
    files = code or (turn.files if turn.files is not None else settings.get("codeToolsEnabled") is not False)
    search = turn.search if turn.search is not None else bool(settings.get("toolsEnabled"))
    skills = _wants_skill_tools(files, search or apps, project, words)
    enabled = [
        *(["web_search"] if search else []),
        *skills,
        *(_CODE_TOOLS if code else _FILE_TOOLS if files else ()),
        *(["update_todos"] if code else []),
        *(["github"] if code and github else []),
        "ask_user",
    ]
    if enabled == ["ask_user"] and not apps:
        return {**fields, "enable_tools": False}
    minutes = int(settings.get("toolCallTimeout") or 5)
    fields.update(
        enable_tools = True,
        enabled_tools = enabled,
        mcp_enabled = apps,
        max_tool_calls_per_message = _call_limit(settings, project),
        tool_call_timeout = 9999 if minutes >= 9999 else minutes * 60,
        background_tool_calls = True,
    )
    for name, key in (
        ("auto_heal_tool_calls", "autoHealToolCalls"),
        ("nudge_tool_calls", "nudgeToolCalls"),
        ("deduplicate_tool_calls", "deduplicateToolCalls"),
    ):
        if isinstance(settings.get(key), bool):
            fields[name] = settings[key]
    if apps and servers is not None:
        fields["mcp_server_ids"] = servers
    return fields


def _connectors(turn: Turn, project: Optional[dict], settings: dict) -> tuple[bool, Optional[list[str]]]:
    """Whether apps are on, and which: None is all of them. A project's own choice is never widened."""
    if turn.connectors is not None:
        on, picked = bool(turn.connectors), list(turn.connectors)
    else:
        on, picked = bool(settings.get("mcpEnabledForChat")), settings.get("mcpChatServerIds")
    picked = picked if isinstance(picked, list) else None
    allowed = (project or {}).get("mcpServerIds")
    if isinstance(allowed, list):
        picked = [one for one in picked if one in allowed] if picked is not None else allowed
    return on and picked != [], picked


def _effort(turn: Turn, settings: dict) -> Optional[str]:
    if turn.effort is not None:
        return "off" if turn.effort in ("off", "none") else turn.effort
    if settings.get("reasoningEnabled") is False:
        return "off"
    level = settings.get("reasoningEffort")
    return "off" if level == "none" else level


def _thinking(turn: Turn, settings: dict, levels: list[str]) -> Optional[str]:
    """How hard to think about this one. On a call nobody waits for that, so it is as little as the model can."""
    if turn.spoken:
        return levels[0] if levels else None
    return _effort(turn, settings)


def _with_note(content: Any, note: str) -> Any:
    if isinstance(content, str):
        return f"{content}\n\n{note}".strip()
    return [*content, {"type": "text", "text": note}]


def loaded_model() -> Optional[dict]:
    """The model that would answer now, with what it can do."""
    from core.scheduled_tasks.scheduler import _sole_kept_model
    from routes.inference import _loaded_slot_ident, _serving_reasoning_flags, get_llama_cpp_backend

    name = _sole_kept_model() or _loaded_slot_ident()
    if not name:
        return None
    llama = get_llama_cpp_backend()
    gguf = bool(getattr(llama, "is_loaded", False))
    thinking = _serving_reasoning_flags() or {}
    return {
        "id": name,
        "gguf": gguf,
        "tools": bool(getattr(llama, "supports_tools", False)) if gguf else True,
        "vision": bool(getattr(llama, "is_vision", False)) if gguf else False,
        "context": getattr(llama, "context_length", None) if gguf else None,
        "thinking": thinking,
        "efforts": efforts.stops(thinking),
        "usual": efforts.usual(thinking),
    }


def running_model() -> Optional[dict]:
    """``loaded_model`` as a device may see it: by its public name, never by a path on this computer."""
    from core.inference.model_ids import display_model_name, public_model_id

    loaded = loaded_model()
    if loaded is None:
        return None
    return {**loaded, "id": public_model_id(loaded["id"]), "name": display_model_name(loaded["id"])}


def build_payload(
    turn: Turn, thread: dict, saved: list[dict], head_id: str, *, timezone: str, level: str
) -> dict:
    from core.scheduled_tasks.scheduler import (
        _chat_sampling,
        _model_is_loaded,
        _reasoning_fields,
    )
    from routes.inference import _connection_model_ref
    from storage import providers_db, studio_db

    project_id = thread.get("projectId")
    project = studio_db.get_chat_project(project_id) if project_id else None
    if project and project.get("archived"):
        project = None
    wanted = turn.model
    connection = _connection_model_ref(wanted) if wanted else None
    if not wanted and _connection_model_ref(thread.get("modelId") or ""):
        connection = _connection_model_ref(thread["modelId"])
        wanted = thread["modelId"]
    settings = _settings(thread, wanted)
    fields: dict[str, Any] = {
        "stream": True,
        "stream_options": {"include_usage": True},
        "thread_id": thread["id"],
    }
    if connection:
        provider = providers_db.get_provider(connection[0])
        if provider is None or not provider["is_enabled"]:
            raise TurnRefused("no_connection", "The connection for this model is turned off.")
        fields.update(
            model = connection[1], provider_id = connection[0], external_model = connection[1]
        )
        about = provider["provider_type"], connection[1], provider
        levels = efforts.connection_stops(*about)
        effort = efforts.fit(_thinking(turn, settings, levels), levels, efforts.connection_usual(*about))
        fields.update(_reasoning_fields(effort, True))
        tools, sees = True, True
        fields.update(_when_full(thread, settings, connection[1], provider))
        # Studio runs the tools here, so the folder lock holds for a connection too.
        fields["run_tools_locally"] = True
    else:
        loaded = loaded_model()
        if wanted and not _model_is_loaded(wanted):
            raise TurnRefused("not_loaded", "This model isn't loaded yet.")
        if loaded is None:
            raise TurnRefused("no_model", "No model is loaded on the computer.")
        fields["model"] = wanted or loaded["id"]
        fields.update(_reasoning_fields(_thinking(turn, settings, loaded["efforts"]), False, loaded["thinking"]))
        fields.update({k: v for k, v in _chat_sampling(settings).items() if v is not None})
        if settings.get("seed") is not None:
            fields["seed"] = settings["seed"]
        if isinstance(settings.get("maxTokens"), int):
            fields["max_tokens"] = settings["maxTokens"]
        fields.update(_when_full(thread, settings, fields["model"]))
        tools, sees = loaded["tools"], loaded["vision"]
        if turn.attachments and any(a.data for a in turn.attachments) and not sees:
            raise TurnRefused("no_vision", "This model doesn't support images.")
    messages, used_tools = messages_for_model(
        thread,
        project,
        saved,
        head_id,
        sees_pictures = sees,
        keep_thinking = settings.get("preserveThinking") is True,
    )
    if turn.spoken and messages and messages[-1]["role"] == "user":
        messages[-1] = {**messages[-1], "content": _with_note(messages[-1]["content"], SPOKEN)}
    instructions = _instructions(thread, project, settings, timezone)
    if instructions:
        messages.insert(0, {"role": "system", "content": instructions})
    if used_tools:
        fields["studio_tool_history"] = True
    # Only a chat the owner gave full access to on the computer, and only from a device trusted
    # with everything; any other device's turn in that chat goes back to asking.
    full_access = settings.get("fullAccess") is True and level == "full" and turn.mode is None
    # The tool reads private repositories without asking, so it is not for a guest's phone. Unconnected it would
    # only show a button, and that is in the window.
    github = level == "full" and github_account.connected()
    return {
        "messages": messages,
        **fields,
        **tool_fields(
            turn, thread, project, settings, supports_tools = tools, full_access = full_access,
            words = [_text_of(m["content"]) for m in messages if m["role"] == "user"], github = github,
        ),
        "user_message_id": head_id,
    }


def _text_of(content: Any) -> str:
    if isinstance(content, str):
        return content
    return "\n".join(p.get("text") or "" for p in content if isinstance(p, dict) and p.get("type") == "text")


async def start_turn(
    turn: Turn, request: Any, subject: str, *, level: str, timezone: str, marks: Optional[dict] = None
) -> dict:
    import asyncio

    from storage import chat_generation_runs_db as runs

    # Asked before anything is saved, so a refused turn leaves no message without an answer.
    if turn.threadId and (busy := await asyncio.to_thread(runs.list_active, turn.threadId)):
        if any(run["id"] == turn.runId for run in busy):
            return {"threadId": turn.threadId, "messageId": turn.messageId, "runId": turn.runId}
        raise TurnRefused("busy", "Wait for the current response to finish.")
    await asyncio.to_thread(check_model, turn)
    if turn.connectors:
        await asyncio.to_thread(lambda: check_connectors(turn.connectors, _settings({}, None), level))
    thread, message = await asyncio.to_thread(save_user_message, turn, marks)
    return await answer(
        turn, thread, message["id"], request, subject, level = level, timezone = timezone
    )


def keep_model(thread: dict, wanted: str) -> None:
    """The chat goes on with the model it was last sent to, here and on the computer."""
    from core.inference.model_ids import public_model_id
    from routes.inference import _connection_model_ref, get_llama_cpp_backend
    from storage import studio_db

    variant = None
    if not _connection_model_ref(wanted):
        loaded = loaded_model()
        if loaded and public_model_id(loaded["id"]) == wanted:
            # A device never sees where a file lies, but the computer needs it to start the model again.
            wanted = loaded["id"]
            variant = getattr(get_llama_cpp_backend(), "hf_variant", None) if loaded["gguf"] else None
    if (thread.get("modelId") or "") != wanted:
        studio_db.update_chat_thread(thread["id"], {"modelId": wanted, "modelGgufVariant": variant})


async def answer(
    turn: Turn, thread: dict, head_id: str, request: Any, subject: str, *, level: str,
    timezone: str,
) -> dict:
    """Start the model on the saved message ``head_id``."""
    import asyncio

    from routes.chat_generation_runs import CreateChatGenerationRun, start_chat_generation_run
    from storage import studio_db

    payload = await asyncio.to_thread(
        lambda: build_payload(
            turn, thread, studio_db.list_chat_messages(thread["id"]), head_id,
            timezone = timezone, level = level,
        )
    )
    run = CreateChatGenerationRun(
        runId = turn.runId,
        threadId = thread["id"],
        userMessageId = head_id,
        assistantMessageId = str(uuid.uuid5(uuid.NAMESPACE_OID, f"bleep:{turn.runId}")),
        requestPayload = payload,
    )
    started = await start_chat_generation_run(run, request, subject, pictures = True, chat_model = True)
    if turn.model:
        await asyncio.to_thread(keep_model, thread, turn.model)
    return {
        "threadId": thread["id"],
        "messageId": head_id,
        "runId": started["id"],
        "answerId": started["assistantMessageId"],
    }


async def answer_again(
    turn: Turn, thread_id: str, message_id: str, request: Any, subject: str, *, level: str,
    timezone: str,
) -> dict:
    """Another answer to a message that has one; the first stays on its own branch."""
    import asyncio

    from storage import chat_generation_runs_db as runs
    from storage import studio_db

    thread = await asyncio.to_thread(studio_db.get_chat_thread, thread_id)
    message = await asyncio.to_thread(studio_db.get_chat_message, thread_id, message_id)
    if thread is None or message is None or message.get("role") != "user":
        raise TurnRefused("no_message", "This message no longer exists.", 404)
    if await asyncio.to_thread(runs.list_active, thread_id):
        raise TurnRefused("busy", "Wait for the current response to finish.")
    await asyncio.to_thread(check_model, turn)
    return await answer(
        turn, thread, message_id, request, subject, level = level, timezone = timezone
    )


def check_model(turn: Turn) -> None:
    from core.scheduled_tasks.scheduler import _model_is_loaded
    from routes.inference import _connection_model_ref
    from storage import studio_db

    wanted = turn.model
    if not wanted and turn.threadId:
        thread = studio_db.get_chat_thread(turn.threadId) or {}
        wanted = thread.get("modelId") if _connection_model_ref(thread.get("modelId") or "") else None
    if wanted and _connection_model_ref(wanted):
        return
    if wanted and not _model_is_loaded(wanted):
        raise TurnRefused("not_loaded", "This model isn't loaded yet.")
    loaded = loaded_model()
    if loaded is None:
        raise TurnRefused("no_model", "No model is loaded on the computer.")
    if any(a.data for a in turn.attachments) and not loaded["vision"]:
        raise TurnRefused("no_vision", "This model doesn't support images.")
