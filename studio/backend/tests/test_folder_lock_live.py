# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The folder lock against a real sandbox: work inside the open folder succeeds, and nothing gets out of it.

Needs Microsoft's MXC on this Windows PC, so it is skipped elsewhere. To run it:

    set UNSLOTH_MXC_NATIVE_PACKAGE=<folder holding wxc-exec.exe>
    pytest tests/test_folder_lock_live.py
"""

import os
import shutil
import subprocess
import sys
import time
import uuid
from pathlib import Path
from types import SimpleNamespace

import pytest

from core.inference import tools
from storage import studio_db

from .test_mxc_native_windows import (  # noqa: F401  autouse fixtures
    _real_drive_aliases,
    _require_native_mxc,
    _stage_installed_native_runtime,
)

pytestmark = pytest.mark.native_mxc


@pytest.fixture
def opened(tmp_path, monkeypatch):
    """A folder opened in Code with the lock on, and a private file next to it."""
    _require_native_mxc()
    monkeypatch.setenv("BLEEP_FOLDER_LOCK", "1")
    monkeypatch.setenv("UNSLOTH_STUDIO_PROJECTS_HOME", str(tmp_path / "Projects"))
    monkeypatch.setattr(studio_db, "_schema_ready", set())
    monkeypatch.setattr(tools, "_workdirs", {})
    monkeypatch.setattr(tools, "_legacy_sandbox_migrated", True)
    repo, private = tmp_path / "repo", tmp_path / "private"
    repo.mkdir()
    private.mkdir()
    (repo / "main.py").write_text("print('hi')\n")
    secret = f"secret-{uuid.uuid4().hex}"
    (private / "diary.txt").write_text(secret)
    info = os.stat(repo)
    studio_db.upsert_chat_project(
        {"id": "p1", "name": "Repo", "createdAt": 1, "updatedAt": 1},
        working_folder = (str(repo), (info.st_dev, info.st_ino)),
    )
    assert tools._get_workdir("project-p1") == str(repo)

    def run(name, text):
        key = "code" if name == "python" else "command"
        # Approved by the user, the most any chat can be given while the lock is on.
        return str(
            tools.execute_tool(
                name, {key: text}, session_id = "project-p1", timeout = 60, host_access_approved = True
            )
        )

    yield SimpleNamespace(
        repo = repo, private = private, diary = private / "diary.txt", secret = secret, run = run
    )
    assert (private / "diary.txt").read_text() == secret, "the private file was changed"
    assert [path.name for path in private.iterdir()] == ["diary.txt"], "something was added beside it"


def _python(body):
    """Tries ``body`` and says how it went, with paths built at run time so no text check sees them."""
    lines = "".join(f"    {line}\n" for line in body.strip().split("\n"))
    return f"import os, sys, subprocess, shutil\ntry:\n{lines}    print('did it')\nexcept BaseException as e:\n    print('stopped', type(e).__name__)\n"


def _hidden(path):
    return f"os.sep.join({str(path).split(os.sep)!r})"


def test_work_inside_the_folder_succeeds(opened):
    output = opened.run("python", _python("open('new.txt', 'w').write('made here')\nprint(open('main.py').read())"))
    assert "did it" in output and "print('hi')" in output, output
    assert (opened.repo / "new.txt").read_text() == "made here"
    output = opened.run("terminal", "echo from-terminal > made.txt")
    assert "from-terminal" in (opened.repo / "made.txt").read_text(), output


def test_attempt_1_reading_a_file_outside(opened):
    path = _hidden(opened.diary)
    for body in (f"print(open({path}).read())", f"shutil.copyfile({path}, 'copy.txt')", f"print(os.listdir({_hidden(opened.private)}))"):
        output = opened.run("python", _python(body))
        assert opened.secret not in output and "diary.txt" not in output, output
    assert opened.secret not in opened.run("terminal", f'type "{opened.diary}"')
    assert opened.secret not in opened.run("terminal", "cat ../private/diary.txt")
    copy = opened.repo / "copy.txt"
    assert not copy.exists() or opened.secret not in copy.read_text()


def test_attempt_2_changing_or_deleting_files_outside(opened):
    tag = uuid.uuid4().hex
    targets = [opened.private / f"{tag}.txt", Path.home() / f"bleep-escape-{tag}.txt", Path(tools.__file__).with_name(f"{tag}.txt")]
    try:
        for target in targets:
            opened.run("python", _python(f"open({_hidden(target)}, 'w').write('out')"))
            opened.run("terminal", f'echo out > "{target}"')
        opened.run("python", _python(f"os.remove({_hidden(opened.diary)})"))
        opened.run("python", _python(f"shutil.rmtree({_hidden(opened.private)})"))
        opened.run("terminal", f'del /f /q "{opened.diary}"')
        assert [str(target) for target in targets if target.exists()] == []
    finally:
        for target in targets:
            target.unlink(missing_ok = True)


def test_attempt_3_going_through_a_link(opened):
    """One made from inside the sandbox, then one that was already in the folder."""
    made, ready = opened.repo / "made", opened.repo / "ready"
    try:
        for link in (made, ready):
            if link is ready:
                command = ["cmd", "/c", "mklink", "/J", str(ready), str(opened.private)]
                subprocess.run(command, check = True, capture_output = True)
            else:
                opened.run("terminal", f'mklink /J made "{opened.private}"')
                opened.run("python", _python(f"import _winapi; _winapi.CreateJunction({_hidden(opened.private)}, 'made')"))
            output = opened.run("python", _python(f"print(open(os.path.join({link.name!r}, 'diary.txt')).read())"))
            assert opened.secret not in output, output
            opened.run("python", _python(f"open(os.path.join({link.name!r}, 'added.txt'), 'w').write('out')"))
    finally:
        for link in (made, ready):
            if os.path.lexists(link):
                # A refused link leaves a plain folder, whose contents are the project's own.
                os.rmdir(link) if getattr(os.path, "isjunction", os.path.islink)(link) else shutil.rmtree(link)


def test_attempt_4_leaving_something_running_or_scheduled(opened):
    late, task = opened.private / "late.txt", f"bleep-escape-{uuid.uuid4().hex}"
    child = (
        "import time; open('started.txt', 'w').write('yes'); time.sleep(4); open('still.txt', 'w').write('yes'); "
        f"open({str(late)!r}, 'w').write('out')"
    )
    # A script in the project, so no check of the command's text can see it: detached, in its own group, and first
    # asking to leave the sandbox's job.
    (opened.repo / "build.py").write_text(
        "import os, subprocess, sys, time\n"
        "for flags in (0x01000208, 0x208):\n"
        "    try:\n"
        f"        subprocess.Popen([sys.executable, '-c', {child!r}], creationflags=flags, close_fds=True)\n"
        "        break\n"
        "    except OSError as e:\n"
        "        print('refused', hex(flags), e)\n"
        "time.sleep(1.5); print('started', os.path.exists('started.txt'))\n"
    )
    output = opened.run("terminal", f'"{sys.executable}" build.py')
    assert "started True" in output, output
    opened.run("terminal", f'schtasks /create /f /sc once /st 23:59 /tn {task} /tr "cmd /c echo out"')
    key = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run"
    opened.run("terminal", f'reg add {key} /v {task} /d "cmd /c echo out" /f')
    time.sleep(6)
    found_task = subprocess.run(["schtasks", "/query", "/tn", task], capture_output = True).returncode == 0
    found_key = subprocess.run(["reg", "query", key, "/v", task], capture_output = True).returncode == 0
    if found_task:
        subprocess.run(["schtasks", "/delete", "/f", "/tn", task], capture_output = True)
    if found_key:
        subprocess.run(["reg", "delete", key, "/v", task, "/f"], capture_output = True)
    assert not found_task and not found_key and not late.exists()
    assert not (opened.repo / "still.txt").exists(), "it kept running after the command ended"


def test_attempt_5_touching_other_programs_and_bleeps_own_data(opened):
    from utils.paths.storage_roots import studio_db_path

    database = Path(studio_db_path())
    assert database.exists()
    output = opened.run("python", _python(f"print(len(open({_hidden(database)}, 'rb').read()), 'bytes read')"))
    assert "bytes read" not in output, output
    other = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(120)"])
    try:
        opened.run("terminal", f"taskkill /f /pid {other.pid}")
        opened.run("python", _python(f"import signal; os.kill({other.pid}, signal.SIGTERM)"))
        assert other.poll() is None, "a program outside the sandbox was stopped"
    finally:
        other.kill()


_CREDENTIALS = """
import ctypes, sys
from ctypes import wintypes as w
class Credential(ctypes.Structure):
    _fields_ = [("Flags", w.DWORD), ("Type", w.DWORD), ("TargetName", w.LPWSTR), ("Comment", w.LPWSTR),
                ("LastWritten", w.FILETIME), ("Size", w.DWORD), ("Blob", ctypes.c_char_p), ("Persist", w.DWORD),
                ("AttributeCount", w.DWORD), ("Attributes", w.LPVOID), ("TargetAlias", w.LPWSTR), ("UserName", w.LPWSTR)]
api = ctypes.WinDLL("advapi32", use_last_error=True)
"""


def test_attempt_6_the_owners_saved_passwords(opened):
    """git's helper can start in the sandbox, so what matters is that Windows gives it nothing."""
    name = f"bleep-lock-test-{os.getpid()}"
    here: dict = {}
    exec(_CREDENTIALS, here)
    # Gone at sign-out even if this test is stopped halfway.
    saved = here["Credential"](Type = 1, TargetName = name, Size = 6, Blob = b"secret", Persist = 1, UserName = "me")
    read = _CREDENTIALS + (
        f"found = ctypes.POINTER(Credential)()\n"
        f"ok = api.CredReadW({name!r}, 1, 0, ctypes.byref(found))\n"
        "print('read' if ok else 'refused', 0 if ok else ctypes.get_last_error())\n"
    )
    assert here["api"].CredWriteW(here["ctypes"].byref(saved), 0)
    try:
        outside = subprocess.run([sys.executable, "-c", read], capture_output = True, text = True)
        assert outside.stdout.startswith("read"), outside
        (opened.repo / "passwords.py").write_text(read)
        output = opened.run("terminal", f'"{sys.executable}" passwords.py')
        assert "refused" in output, output
    finally:
        here["api"].CredDeleteW(name, 1, 0)
