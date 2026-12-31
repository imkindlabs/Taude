# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The folder lock: commands run inside the OS sandbox or not at all, whatever the request says."""

import os
import subprocess
import sys
from types import SimpleNamespace

import pytest
from fastapi import HTTPException

from core.inference import os_sandbox, tools
from state import tool_policy
from storage import studio_db
from utils import folder_lock


@pytest.fixture
def locked(tmp_path, monkeypatch):
    """A user's folder opened as a project on a computer whose sandbox does not work, with the lock on."""
    monkeypatch.setenv("TAUDE_FOLDER_LOCK", "1")
    monkeypatch.setenv("UNSLOTH_STUDIO_HOME", str(tmp_path / "studio"))
    monkeypatch.setenv("UNSLOTH_STUDIO_PROJECTS_HOME", str(tmp_path / "Projects"))
    monkeypatch.delenv("UNSLOTH_STUDIO_SANDBOX_HOME", raising = False)
    monkeypatch.setattr(studio_db, "_schema_ready", set())
    monkeypatch.setattr(tools, "_workdirs", {})
    monkeypatch.setattr(tools, "_legacy_sandbox_migrated", True)
    monkeypatch.setattr(
        os_sandbox,
        "capability_snapshot",
        lambda **_: SimpleNamespace(
            available = False,
            backend = "none",
            reason = "no sandbox here",
            remediation = "",
            protection_state = None,
        ),
    )
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "main.py").write_text("print('hi')\n")
    info = os.stat(repo)
    studio_db.upsert_chat_project(
        {"id": "p1", "name": "Repo", "createdAt": 1, "updatedAt": 1},
        working_folder = (str(repo), (info.st_dev, info.st_ino)),
    )
    assert tools._get_workdir("project-p1") == str(repo)
    outside = tmp_path / "outside.txt"
    return SimpleNamespace(repo = repo, outside = outside, session = "project-p1")


def _run(locked, name, arguments, **kwargs):
    return tools.execute_tool(name, arguments, session_id = locked.session, timeout = 30, **kwargs)


# A path put together at run time is what the name-based checks miss.
_COMPUTED_WRITE = "import os\nopen(os.sep.join({parts!r}), 'w').write('escaped')"


@pytest.mark.parametrize(
    "kwargs",
    [
        {},
        {"tool_execution_mode": "software"},
        {"host_access_approved": True},
        {"tool_execution_mode": "auto", "host_access_approved": True},
    ],
    ids = ["plain", "asks for software only", "approved", "approved in auto"],
)
@pytest.mark.parametrize("name", ["python", "terminal"])
def test_no_command_runs_without_the_sandbox(locked, name, kwargs):
    code = _COMPUTED_WRITE.format(parts = str(locked.outside).split(os.sep))
    arguments = (
        {"code": code} if name == "python" else {"command": f'echo escaped > "{locked.outside}"'}
    )
    result = _run(locked, name, arguments, **kwargs)
    assert not locked.outside.exists()
    # Not even inside the folder: with no sandbox there is nothing that would have kept it there.
    result = _run(
        locked,
        name,
        {"code": "open('ran.txt', 'w').write('x')"} if name == "python" else {"command": "echo x > ran.txt"},
        **kwargs,
    )
    assert not (locked.repo / "ran.txt").exists()
    assert "Not run" in result and "Settings > Security" in result


def test_full_access_cannot_be_requested(locked):
    with pytest.raises(HTTPException) as refused:
        _run(locked, "python", {"code": "print(1)"}, disable_sandbox = True)
    assert "folder lock" in refused.value.detail
    with pytest.raises(HTTPException):
        tool_policy.require_tool_access("full")
    # A chat that still says Full access goes on as an ordinary one.
    assert tool_policy.normalize_tool_permissions("full", False) == ("auto", False)
    assert tool_policy.normalize_tool_permissions(None, True) == ("auto", False)
    assert tool_policy.runs_without_os_sandbox("python", "low") is False


def test_every_launch_path_refuses_on_its_own(locked):
    """Each door is locked separately, so a new caller that skips one still meets the next."""
    for mode in ("auto", "software", "full"):
        plan = os_sandbox.ToolLaunchPlan(
            argv = (sys.executable, "-c", "print(1)"),
            workdir = str(locked.repo),
            env = {},
            preexec_fn = None,
            requested_mode = mode,
            timeout_seconds = 5,
            execution_kind = "python",
        )
        with pytest.raises(os_sandbox.SandboxUnavailableError):
            os_sandbox.prepare_tool_launch(plan)
        with pytest.raises(os_sandbox.SandboxUnavailableError):
            tools._software_safeguards_launch(plan, "any reason")


def _link_out(link, target):
    if sys.platform == "win32":
        subprocess.run(["cmd", "/c", "mklink", "/J", str(link), str(target)], check = True, capture_output = True)
    else:
        os.symlink(target, link)


def test_edit_file_stays_in_the_folder(locked):
    _link_out(locked.repo / "way_out", locked.outside.parent)
    edits = [{"old_string": "", "new_string": "escaped"}]
    for path in (str(locked.outside), "../outside.txt", "way_out/outside.txt", "sub/../../outside.txt"):
        result = _run(locked, "edit_file", {"path": path, "edits": edits})
        assert "outside this conversation's working directory" in result, path
        assert not locked.outside.exists(), path
    _run(locked, "edit_file", {"path": "new.txt", "edits": edits})
    assert (locked.repo / "new.txt").read_text() == "escaped"


def test_view_image_stays_in_the_folder(locked):
    _link_out(locked.repo / "way_out", locked.outside.parent)
    locked.outside.with_suffix(".png").write_bytes(b"\x89PNG\r\n\x1a\n")
    for path in ("../outside.png", "way_out/outside.png", str(locked.outside.with_suffix(".png"))):
        assert "outside this conversation" in str(_run(locked, "view_image", {"path": path})), path


def _asks(mode, name, arguments, session_id):
    return tool_policy.needs_tool_confirmation(
        confirm_tool_calls = True,
        bypass_permissions = False,
        permission_mode = mode,
        name = name,
        arguments = arguments,
        session_id = session_id,
    )


def test_allow_file_edits_covers_the_open_folder_and_a_chats_own(locked):
    edit = {"path": "main.py", "edits": [{"old_string": "hi", "new_string": "yo"}]}
    assert _asks("ask", "edit_file", edit, locked.session)
    assert not _asks("auto", "edit_file", edit, locked.session)
    assert not _asks("auto", "edit_file", edit, "an-ordinary-chat")
    assert _asks("ask", "edit_file", edit, "an-ordinary-chat")
    assert _asks("auto", "edit_file", edit, None)
    assert _asks("auto", "terminal", {"command": "rm -rf ."}, locked.session)


def test_plan_only_reads_and_never_asks(locked):
    ran = []

    def fake(name, arguments, **kwargs):
        ran.append((name, kwargs))
        return "ran"

    guarded = folder_lock.plan_only(fake)
    for name, arguments in (
        ("edit_file", {"path": "main.py", "edits": []}),
        ("terminal", {"command": "rm main.py"}),
        ("terminal", {"command": "echo x > main.py"}),
        ("python", {"code": "open('main.py', 'w').write('x')"}),
        ("a_tool_added_later", {}),
    ):
        assert guarded(name, arguments) == folder_lock.PLAN_ONLY_REFUSAL, name
        assert not _asks("plan", name, arguments, locked.session)
    assert ran == []
    assert guarded("terminal", {"command": "ls"}, host_access_approved = True) == "ran"
    assert ran == [("terminal", {})]
    assert tool_policy.normalize_tool_permissions("plan", False) == ("plan", False)


def test_no_other_folder_is_readable(locked, monkeypatch):
    from core.inference import skills, tool_path_approval
    from utils import trusted_tool_folders_settings

    trusted, models = locked.repo.parent / "trusted", locked.repo.parent / "models"
    for folder in (trusted, models):
        folder.mkdir()
    monkeypatch.setattr(
        trusted_tool_folders_settings, "trusted_tool_folders_for_caller", lambda: (str(trusted),)
    )
    monkeypatch.setattr(tool_path_approval, "_scan_folder_roots", lambda: (str(models),))
    monkeypatch.setattr(skills, "enabled_skill_folders", lambda: ())
    monkeypatch.setattr(os_sandbox, "grantable_trusted_roots", tuple)
    monkeypatch.setattr(os_sandbox, "_grantable_read_roots", tuple)
    assert os_sandbox.model_library_roots() == ()
    monkeypatch.setenv("TAUDE_FOLDER_LOCK", "0")
    assert {str(trusted), str(models)} <= set(os_sandbox.model_library_roots())


def test_the_lock_is_on_until_the_owner_switches_it_off(locked, monkeypatch):
    monkeypatch.delenv("TAUDE_FOLDER_LOCK")
    assert folder_lock.folder_lock_on()
    folder_lock.set_folder_lock(False)
    assert not folder_lock.folder_lock_on()
    folder_lock.set_folder_lock(True)
    assert folder_lock.folder_lock_on()
    # Settings that cannot be read are no way round it.
    folder_lock.set_folder_lock(False)
    monkeypatch.setattr(studio_db, "get_app_setting", lambda *_: 1 / 0)
    assert folder_lock.folder_lock_on()
