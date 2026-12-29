# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Websites that are being built here: which ones are found, how a locked one is opened from outside,
and how a linked phone visits them."""

import asyncio
import http.client
import os
import socket
import subprocess
import sys
import time
from types import SimpleNamespace

import psutil
import pytest

from core.inference import site_doors, tool_tasks, websites
from core.linked_devices import access
from core.linked_devices.visits import NoSite, Visits

windows = pytest.mark.skipif(sys.platform != "win32", reason = "only Windows hides a locked port")


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def test_other_systems_do_without_the_windows_part(monkeypatch):
    """Every command asks this file whether it serves something, so it has to load everywhere."""
    import importlib.util

    from core.inference import doorman

    monkeypatch.setattr(sys, "platform", "linux")
    monkeypatch.delattr(doorman, "inside", raising = False)
    for only_there in ("_winapi", "msvcrt", "winreg"):
        monkeypatch.setitem(sys.modules, only_there, None)
    monkeypatch.delitem(sys.modules, "core.inference.doorman.inside", raising = False)
    spec = importlib.util.spec_from_file_location("core.inference.site_doors_elsewhere", site_doors.__file__)
    elsewhere = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(elsewhere)
    assert elsewhere.reads_like_a_server("npm run dev")
    assert elsewhere.address(3000) is None
    assert elsewhere.DOORMAN == site_doors.DOORMAN and elsewhere.DOORMAN.is_file()


def until(true, seconds = 15):
    ends = time.monotonic() + seconds
    while time.monotonic() < ends:
        if found := true():
            return found
        time.sleep(0.1)
    raise AssertionError("it never happened")


@pytest.fixture
def shop(tmp_path):
    folder = tmp_path / "shop"
    folder.mkdir()
    (folder / "index.html").write_text("<title>Corner &amp;  Shop</title><h1>Hi</h1>")
    return folder


@pytest.fixture
def served(shop):
    port = free_port()
    server = subprocess.Popen(
        [sys.executable, "-m", "http.server", str(port), "--bind", "127.0.0.1"],
        cwd = shop, stdout = subprocess.DEVNULL, stderr = subprocess.DEVNULL,
    )
    until(lambda: port in site_doors.ports_of(server.pid, site_doors.listening()))
    yield SimpleNamespace(port = port, pid = server.pid, folder = shop)
    server.kill()
    server.wait()


@pytest.fixture
def nothing_else(monkeypatch):
    monkeypatch.setattr(tool_tasks, "running_tasks", lambda account_id = None: [])
    monkeypatch.setattr(websites, "_project_folders", lambda: [])


@pytest.mark.parametrize(
    ("said", "read"),
    [
        (b"HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n<title>\n A  &lt;b&gt; </title>", (True, "A <b>")),
        (b"HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=latin-1\r\n\r\n<title>caf\xe9</title>", (True, "caf\xe9")),
        (b"HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=nonsense\r\n\r\n<title>x</title>", (True, "x")),
        (b"HTTP/1.1 302 Found\r\nLocation: /login\r\n\r\n", (True, "")),
        (b'HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n{"text/html":1}', (False, "")),
        (b"HTTP/1.1 400 Bad Request\r\n\r\nWebSockets request was expected", (False, "")),
        (b"SSH-2.0-OpenSSH_9.5\r\n", None),
        (b"", None),
    ],
)
def test_what_an_answer_says(said, read):
    assert websites.read_answer(said) == read


@pytest.mark.parametrize(
    ("command", "server"),
    [
        ("npm run dev", True), ("python -m http.server 8000", True), ("npx vite", True), ("php -S localhost:80", True),
        ("flask --app shop run", True), ("node server.js", True), ("import uvicorn; uvicorn.run(app)", True),
        ("demo.launch()", True), ("git status", False), ("pytest -q", False), ("pip install x > /dev/null", False),
        ("python restart_counter.py", False), ("dir C:\\dev", False),
    ],
)
def test_which_commands_read_like_a_server(command, server):
    assert site_doors.reads_like_a_server(command) is server


def test_a_website_from_a_projects_folder_is_found(served, nothing_else, monkeypatch):
    monkeypatch.setattr(websites, "_project_folders", lambda: [(os.path.normcase(os.path.realpath(served.folder)), "p1")])
    monkeypatch.setattr(websites, "_own_processes", lambda: {os.getpid()})
    site = websites.on_port(served.port)
    assert (site.title, site.page, site.project, site.thread) == ("Corner & Shop", True, "p1", None)


def test_nothing_else_that_listens_is_shown(served, nothing_else, tmp_path, monkeypatch):
    other = tmp_path / "shop-2"
    monkeypatch.setattr(websites, "_project_folders", lambda: [(os.path.normcase(str(other)), "p2")])
    monkeypatch.setattr(websites, "_own_processes", lambda: {os.getpid()})
    assert websites.on_port(served.port) is None


def test_what_bleep_runs_for_itself_is_not_shown(served, nothing_else, monkeypatch):
    # Started from a project's folder as well, but by Bleep: a model server, say.
    monkeypatch.setattr(websites, "_project_folders", lambda: [(os.path.normcase(os.path.realpath(served.folder)), "p1")])
    assert websites.on_port(served.port) is None


def test_a_chats_own_command_is_found_and_the_model_hears_the_address(served, nothing_else, monkeypatch):
    task = tool_tasks.ToolTask("u", "bg-x", "terminal", "serve", "", "t1", None, state = "running", pid = served.pid)
    monkeypatch.setattr(tool_tasks, "running_tasks", lambda account_id = None: [task])
    assert websites.on_port(served.port).thread == "t1"
    assert f"The user can open it at http://localhost:{served.port}." in tool_tasks.status_text(task, 5)
    notices = tool_tasks._handoff_statuses(task, "bg-x", tool_tasks._where_to_open(task))
    assert sorted(notices, key = len, reverse = True) == notices
    assert "localhost" in notices[1] and "localhost" not in notices[-1]


def test_the_computers_own_window_sees_what_a_chat_left_running(monkeypatch):
    from routes import tool_tasks as routes

    def task(name, running):
        return SimpleNamespace(id = name, running = lambda: running)

    page = websites.Website(5601, ("127.0.0.1", 5601), page = True, title = "Shop", thread = "t1")
    behind = websites.Website(5602, ("127.0.0.1", 5602), thread = "t1")
    other = websites.Website(5188, ("127.0.0.1", 5188), page = True, project = "p1")
    left = {"t1": [task("old", True), task("over", False), task("new", True)], "t2": []}
    monkeypatch.setattr(websites, "current", lambda fresh = False: [page, behind, other])
    monkeypatch.setattr(tool_tasks, "thread_tasks", left.get)
    monkeypatch.setattr(routes, "_public", lambda task, tail: {"id": task.id})

    assert [site["port"] for site in routes.get_websites("me")["sites"]] == [5601, 5188]
    chat = routes.get_running_tool_tasks("t1", "me")
    assert [one["id"] for one in chat["tasks"]] == ["new", "old"]
    assert chat["sites"] == [{"port": 5601, "title": "Shop", "thread_id": "t1", "project_id": None}]
    assert routes.get_running_tool_tasks("t2", "me") == {"tasks": [], "sites": []}


def test_only_full_control_may_look():
    for method, path in (("GET", "/api/linked/websites"), ("POST", "/api/linked/websites/3000/visits/ab12"), ("POST", "/api/linked/websites/visits/ab12")):
        assert [access.may(level, method, path) for level in access.LEVELS] == [False, False, True]
    assert access.needed_level("POST", "/api/linked/websites/3000/x") is None


def pieces(raw):
    while raw:
        size = int.from_bytes(raw[:4], "big")
        yield raw[4 : 4 + size]
        raw = raw[4 + size :]


def test_a_visit_carries_both_ways_and_ends():
    async def echo(reader, writer):
        while line := await reader.readline():
            writer.write(b"heard " + line)
            if line == b"bye\n":
                break
        writer.close()

    async def run():
        server = await asyncio.start_server(echo, "127.0.0.1", 0)
        address = server.sockets[0].getsockname()
        visits, visit = Visits(), "0123456789abcdef"
        answers = await visits.begin("phone", visit, address, b"one\n")
        with pytest.raises(NoSite):
            await visits.begin("phone", visit, address, b"")
        with pytest.raises(NoSite):
            await visits.say("another phone", visit, b"mine now\n")
        heard = b""
        async for raw in answers:
            for piece in pieces(raw):
                heard += piece
            if heard == b"heard one\n":
                await visits.say("phone", visit, b"bye\n")
        assert heard == b"heard one\nheard bye\n" and not visits._open
        with pytest.raises(NoSite):
            await visits.say("phone", visit, b"x")
        server.close()
        with pytest.raises(NoSite):
            await visits.begin("phone", "f" * 16, ("127.0.0.1", free_port()), b"")

    asyncio.run(run())


def test_a_quiet_visit_still_beats(monkeypatch):
    monkeypatch.setattr("core.linked_devices.visits.BEAT_S", 0.05)

    async def run():
        server = await asyncio.start_server(lambda r, w: asyncio.sleep(0), "127.0.0.1", 0)
        visits = Visits()
        answers = await visits.begin("phone", "0" * 16, server.sockets[0].getsockname(), b"")
        assert [await anext(answers) for _ in range(3)] == [bytes(4)] * 3
        await answers.aclose()
        assert not visits._open
        server.close()

    asyncio.run(run())


@windows
def test_a_locked_website_is_opened_through_its_door(shop):
    port = free_port()
    door = site_doors.Door()
    try:
        env = {**os.environ}
        line = door.wrap(subprocess.list2cmdline([sys.executable, "-m", "http.server", str(port), "--bind", "127.0.0.1"]), env)
        command = subprocess.Popen(line, cwd = shop, env = env, stdout = subprocess.DEVNULL, stderr = subprocess.DEVNULL)
        address = until(lambda: site_doors.address(port))
        assert address == ("::1", port)
        for _ in range(3):
            asked = http.client.HTTPConnection(*address, timeout = 5)
            asked.request("GET", "/")
            assert b"<h1>Hi</h1>" in asked.getresponse().read()
        inside = psutil.Process(command.pid).children(recursive = True)
        for one in (*inside, command):  # the lock ends everything inside with the command
            one.kill()
        until(lambda: site_doors.address(port) is None)
    finally:
        door.close()
    assert site_doors.address(port) is None
    with pytest.raises(OSError):
        socket.create_connection(("::1", port), 1)


@windows
def test_the_doorman_changes_nothing_about_the_command():
    door = site_doors.Door()
    try:
        for command, code, said in (
            ('cmd /d /s /c "echo hi "there" & echo bad 1>&2 & exit 7"', 7, b'hi "there" \r\nbad  \r\n'),
            ('cmd /d /s /c "exit /b -1073741819"', 3221225477, b""),
            ('cmd /d /s /c "set BLEEP"', 1, None),
        ):
            env = {key: value for key, value in os.environ.items() if not key.startswith("BLEEP")}
            line = door.wrap(command, env)
            done = subprocess.run(line, env = env, stdout = subprocess.PIPE, stderr = subprocess.STDOUT)
            assert done.returncode == code
            assert said is None or done.stdout == said
    finally:
        door.close()


@windows
def test_a_stranger_does_not_get_in():
    from core.inference.doorman import inside

    door = site_doors.Door()
    try:
        pipe = inside.Pipe.open(door._name)
        pipe.sendall(b"x" * 32)
        assert pipe.recv(10) == b""
        assert not door._waiting
    finally:
        door.close()


@windows
def test_the_lock_starts_the_doorman(tmp_path, monkeypatch):
    from core.inference import mxc_policy, os_sandbox

    monkeypatch.setattr(mxc_policy, "_scan_workdir", lambda *a, **k: ())
    plan = os_sandbox.ToolLaunchPlan(
        argv = (sys.executable, "-u", "x.py"), workdir = str(tmp_path), env = {"PATH": ""}, execution_kind = "python", visited = True
    )
    door = site_doors.Door()
    try:
        config = mxc_policy.build_launch_request(plan, door = door)["config"]
        bare = mxc_policy.build_launch_request(plan)["config"]
    finally:
        door.close()
    env = dict(one.split("=", 1) for one in config["process"]["env"])
    assert env["BLEEP_DOORMAN"].endswith("\n" + bare["process"]["commandLine"])
    assert "inside.py" in config["process"]["commandLine"]
    readable = [os.path.normcase(path) for path in config["filesystem"]["readonlyPaths"]]
    assert any(os.path.normcase(str(door.INSIDE)).startswith(path) for path in readable)
    # Being visited opens nothing outwards.
    assert config["network"] == bare["network"] and config["network"]["ingress"]["hostLoopback"] == "deny"
    assert config["filesystem"]["readwritePaths"] == bare["filesystem"]["readwritePaths"]
