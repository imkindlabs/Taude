# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The folder lock: Python and Terminal run inside the OS sandbox or not at all.

On by default. While it is on nothing a chat, a request or an approval says can loosen it: no
software-only fallback, no Full access, no run on the host for a folder the user picked. Only the
owner can switch it off, in Settings > Security."""

import os

FOLDER_LOCK_ENV = "TAUDE_FOLDER_LOCK"
FOLDER_LOCK_SETTING = "folderLock"


def locked_by_environment() -> bool:
    return os.environ.get(FOLDER_LOCK_ENV) in ("0", "1")


def folder_lock_on() -> bool:
    env = os.environ.get(FOLDER_LOCK_ENV)
    if env in ("0", "1"):
        return env == "1"
    try:
        from storage.studio_db import get_app_setting
        return get_app_setting(FOLDER_LOCK_SETTING, True) is not False
    except Exception:  # noqa: BLE001 - settings that cannot be read never open the lock
        return True


def set_folder_lock(on: bool) -> None:
    from storage.studio_db import upsert_app_settings
    upsert_app_settings({FOLDER_LOCK_SETTING: bool(on)}, read_back = False)


PLAN_ONLY_REFUSAL = (
    "Not run: Plan only is on, so nothing may be changed. Look around with plain commands that only read "
    "(dir or ls, type or cat, findstr or grep, git status, git log, git diff, git grep) and relative "
    "paths, then give the user the plan as your answer. They pick another permission to carry it out."
)


def _only_reads(arguments, session_id) -> bool:
    try:
        from core.inference.reading_commands import only_reads
        from core.inference.tools import _tool_workdir_for_guard
        return only_reads(str(arguments.get("command", "")), _tool_workdir_for_guard(session_id))
    except Exception:  # noqa: BLE001 - as above
        return False


def plan_only(execute_tool, is_on = lambda: True):
    """``execute_tool`` for Plan only: while ``is_on``, a call that could change anything is refused, not asked about."""
    from functools import wraps

    @wraps(execute_tool)
    def guarded(name, arguments, *args, **kwargs):
        if not is_on():
            return execute_tool(name, arguments, *args, **kwargs)
        from core.inference.tools import is_high_risk_tool_call, is_potentially_unsafe_tool_call
        # Reading a web page changes nothing here, so it keeps the everyday check, not the read-only one.
        check = is_high_risk_tool_call if name == "web_search" else is_potentially_unsafe_tool_call
        try:
            unsafe = check(name, arguments)
        except Exception:  # noqa: BLE001 - a call that cannot be read could do anything
            unsafe = True
        if unsafe and name == "terminal":
            unsafe = not _only_reads(arguments, kwargs.get("session_id"))
        if unsafe:
            return PLAN_ONLY_REFUSAL
        # Its answer was "only reads", which holds inside the sandbox; an approval never widens that.
        kwargs.pop("host_access_approved", None)
        return execute_tool(name, arguments, *args, **kwargs)

    return guarded
