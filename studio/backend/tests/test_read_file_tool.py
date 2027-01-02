# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Reading somebody's folder without running a command."""

import asyncio
import os
from types import SimpleNamespace

import pytest

from core.inference import read_file as module
from core.inference.read_file import READ_FILE_TOOL, read_file


@pytest.fixture
def folder(tmp_path):
    root = tmp_path / "shop"
    (root / "src").mkdir(parents = True)
    (root / "node_modules" / "left").mkdir(parents = True)
    (root / "node_modules" / "left" / "index.js").write_text("total", encoding = "utf-8")
    (root / "prices.py").write_bytes("def total(items):\r\n    return 0  # é\r\n".encode())
    (root / "src" / "cart.py").write_text("from prices import total\nTOTAL = 1\n", encoding = "utf-8")
    (root / "logo.png").write_bytes(b"\x89PNG\0")
    (root / "data.bin").write_bytes(b"\0\1\2")
    (root / ".env").write_text("TOKEN=total", encoding = "utf-8")
    (tmp_path / "outside.txt").write_text("total", encoding = "utf-8")
    return root


def test_a_folder_is_listed_with_what_is_in_its_folders(folder):
    listed = read_file({"path": "."}, str(folder))
    assert listed.startswith("Files in .:\nnode_modules/\nsrc/\n  cart.py (")
    assert "index.js" not in listed and "prices.py (" in listed
    assert read_file({}, str(folder)) == listed == read_file({"path": str(folder)}, str(folder))


def test_a_file_comes_as_it_is_written(folder):
    text = read_file({"path": "prices.py"}, str(folder))
    assert text == "prices.py (2 lines):\ndef total(items):\n    return 0  # é"
    for same in ("./prices.py", "/mnt/data/prices.py", str(folder / "prices.py")):
        assert read_file({"path": same}, str(folder)) == text


def test_a_long_file_goes_on_where_it_stopped(folder):
    (folder / "long.txt").write_text("\n".join(f"line {n}" for n in range(1, 1001)), encoding = "utf-8")
    first = read_file({"path": "long.txt"}, str(folder))
    assert first.startswith("long.txt, lines 1 to 800 of 1000:\nline 1\n")
    assert first.endswith("line 800\n(Go on with from_line=801.)")
    rest = read_file({"path": "long.txt", "from_line": "801"}, str(folder))
    assert rest.startswith("long.txt, lines 801 to 1000 of 1000:\nline 801\n") and rest.endswith("line 1000")
    assert "only 1000 lines" in read_file({"path": "long.txt", "from_line": 1001}, str(folder))


def test_find_names_file_and_line(folder):
    assert read_file({"path": ".", "find": "TOTAL"}, str(folder)).splitlines() == [
        "prices.py:1: def total(items):",
        "src/cart.py:1: from prices import total",
        "src/cart.py:2: TOTAL = 1",
    ]
    assert read_file({"path": "src/cart.py", "find": "= 1"}, str(folder)) == "src/cart.py:2: TOTAL = 1"
    assert read_file({"path": ".", "find": "nothing like it"}, str(folder)).startswith("'nothing like it' is not in")


@pytest.mark.parametrize("path", ["../outside.txt", "..", "C:\\Windows\\win.ini", "/etc/hosts", ".git/config"])
def test_nothing_outside_the_folder_is_opened(folder, path):
    for arguments in ({"path": path}, {"path": path, "find": "total"}):
        assert read_file(arguments, str(folder)).startswith("Error:")


def test_keys_and_what_is_no_text_stay_closed(folder):
    assert "passwords or keys" in read_file({"path": ".env"}, str(folder))
    assert ".env" not in read_file({"path": ".", "find": "total"}, str(folder))
    assert "view_image" in read_file({"path": "logo.png"}, str(folder))
    assert "no text" in read_file({"path": "data.bin"}, str(folder))


def test_a_wrong_name_gets_the_right_one(folder):
    assert read_file({"path": "cart.py"}, str(folder)) == (
        "Error: there is no file 'cart.py'. Did you mean src/cart.py?"
    )


def test_a_link_out_of_the_folder_is_not_followed(folder):
    try:
        os.symlink(folder.parent, folder / "up", target_is_directory = True)
    except OSError:
        pytest.skip("links need a right this account does not have")
    assert read_file({"path": "up/outside.txt"}, str(folder)).startswith("Error:")
    assert "outside" not in read_file({"path": ".", "find": "total"}, str(folder))


def test_word_files_come_as_text(folder):
    docx = pytest.importorskip("docx")
    document = docx.Document()
    document.add_paragraph("The lamp is checked first.")
    document.save(str(folder / "log.docx"))
    assert "The lamp is checked first." in read_file({"path": "log.docx"}, str(folder))
    (folder / "broken.pdf").write_bytes(b"not a pdf")
    assert "no text" in read_file({"path": "broken.pdf"}, str(folder))


def _offered(monkeypatch, enabled, *, folder = True, waits = False):
    from core.inference import tools
    from routes import inference

    async def in_folder(_payload, _tools):
        return folder

    monkeypatch.setattr(inference, "_tools_run_in_user_folder", in_folder)
    monkeypatch.setattr(tools, "commands_wait_for_the_sandbox", lambda: waits)
    chosen = [tool for tool in tools.ALL_TOOLS if tool["function"]["name"] in enabled]
    picked = asyncio.run(inference._tools_for_a_picked_folder(SimpleNamespace(), chosen))
    return [tool["function"]["name"] for tool in picked]


def test_it_is_offered_in_a_picked_folder_and_commands_only_when_they_can_run(monkeypatch):
    code, chat = ("python", "terminal", "edit_file"), ("python", "edit_file")
    assert _offered(monkeypatch, code) == ["python", "terminal", "read_file", "edit_file"]
    assert _offered(monkeypatch, code, waits = True) == ["read_file", "edit_file"]
    # Chat keeps python, whose refusal tells how to set the sandbox up when a chart is asked for.
    assert _offered(monkeypatch, chat, waits = True) == ["python", "read_file", "edit_file"]
    assert _offered(monkeypatch, code, folder = False, waits = True) == ["python", "terminal", "edit_file"]
    assert _offered(monkeypatch, ("web_search",)) == ["web_search"]


def test_the_model_is_told_how_to_look_and_that_commands_wait():
    from routes.inference import _COMMANDS_WAIT_TIP, _project_folder_tip

    ready = _project_folder_tip({"read_file", "edit_file", "python", "terminal"})
    waiting = _project_folder_tip({"read_file", "edit_file"})
    assert "read them with the read_file tool" in ready and _COMMANDS_WAIT_TIP not in ready
    assert "read them with the read_file tool" in waiting and _COMMANDS_WAIT_TIP in waiting
    assert _COMMANDS_WAIT_TIP not in _project_folder_tip({"read_file", "edit_file"}, plan_only = True)


def test_it_never_asks_and_works_under_plan_only():
    from core.inference.tools import is_always_safe_tool, is_potentially_unsafe_tool_call

    name = READ_FILE_TOOL["function"]["name"]
    assert name == module.READ_FILE_TOOL_NAME == "read_file"
    assert is_always_safe_tool(name)
    assert not is_potentially_unsafe_tool_call(name, {"path": "prices.py"})
