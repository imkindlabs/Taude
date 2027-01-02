# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The way in from anywhere stays open: it is opened again when it fails, falls over or goes silent."""

import asyncio
import sys
import threading
import time
from types import SimpleNamespace

import pytest

import cloudflare_tunnel as ct
from core.linked_devices import gate, link, tunnel

PROGRAM = '''
import pathlib, sys, time
here = pathlib.Path(__file__).parent
runs = here / "runs"
turn = len(runs.read_text().splitlines()) if runs.exists() else 0
with runs.open("a") as out:
    out.write(" ".join(sys.argv[1:]) + "\\n")
does = (here / "plan").read_text().split()
do = does[min(turn, len(does) - 1)]
if do == "busy":
    print("failed: quick tunnel provisioning failed with status 429 Too Many Requests", flush = True)
    sys.exit(1)
if do == "offline":
    print("dial tcp: lookup api.trycloudflare.com: no such host", flush = True)
    sys.exit(1)
print(f"https://quiet-fox-{turn}.trycloudflare.com", flush = True)
print("Registered tunnel connection", flush = True)
if do == "falls":
    time.sleep(0.4)
    sys.exit(1)
time.sleep(60)
'''


@pytest.fixture
def program(tmp_path, monkeypatch):
    """The real tunnel class around a pretend cloudflared: ``python tunnel --url …`` runs the file above."""
    (tmp_path / "tunnel").write_text(PROGRAM)
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(ct, "ensure_cloudflared", lambda: sys.executable)
    monkeypatch.setattr(ct, "find_cloudflared", lambda: sys.executable)
    monkeypatch.setattr(ct, "_wait_for_dns", lambda _host, _until: None)
    monkeypatch.setattr(tunnel, "answers", lambda _url, _path: True)
    monkeypatch.setattr(tunnel, "_PAUSES", (0.05,))
    monkeypatch.setattr(tunnel, "_READY_SECONDS", 15.0)
    monkeypatch.setattr(tunnel, "_REACH_AGAIN_SECONDS", 0.02)

    def plan(*does):
        (tmp_path / "plan").write_text(" ".join(does))

    plan("holds")
    return SimpleNamespace(plan = plan, runs = lambda: (tmp_path / "runs").read_text().splitlines())


@pytest.fixture
def keeper():
    moved = []
    made = tunnel.Keeper(lambda: 4321, gate.PATH, moved.append)
    made.heard = moved
    yield made
    made.stop()
    if made._thread is not None:
        made._thread.join(10)
        assert not made._thread.is_alive()


def until(done, seconds = 20):
    end = time.monotonic() + seconds
    while not done():
        assert time.monotonic() < end, "waited too long"
        time.sleep(0.01)


def test_it_opens_and_says_where(program, keeper):
    assert keeper.state == "starting"
    keeper.start()
    until(lambda: keeper.url)
    assert (keeper.state, keeper.error) == ("on", None)
    assert keeper.heard == ["https://quiet-fox-0.trycloudflare.com"]
    assert program.runs() == ["--url http://127.0.0.1:4321 --no-autoupdate"]
    opened = keeper._tunnel
    keeper.stop()
    assert not opened.is_running() and keeper.url is None


def test_a_start_without_internet_is_tried_again_and_another_way(program, keeper):
    program.plan("offline", "offline", "holds")
    keeper.start()
    until(lambda: keeper.url)
    assert keeper.error is None
    assert ["http2" in run for run in program.runs()] == [False, True, False]


def test_one_that_falls_over_is_opened_again_at_its_new_address(program, keeper):
    program.plan("falls", "holds")
    keeper.start()
    until(lambda: keeper.url == "https://quiet-fox-1.trycloudflare.com")
    assert keeper.heard == [
        "https://quiet-fox-0.trycloudflare.com", None, "https://quiet-fox-1.trycloudflare.com",
    ]


def test_one_that_runs_but_carries_nothing_is_replaced(program, keeper, monkeypatch):
    dead = threading.Event()
    monkeypatch.setattr(tunnel, "_ASK_AGAIN_SECONDS", 0.02)
    monkeypatch.setattr(
        tunnel, "answers", lambda url, _path: not (dead.is_set() and "fox-0" in url)
    )
    keeper.start()
    until(lambda: keeper.url)
    dead.set()
    keeper.look()
    until(lambda: keeper.url == "https://quiet-fox-1.trycloudflare.com")


def test_being_offline_does_not_cost_the_address(program, keeper, monkeypatch):
    asked = []
    monkeypatch.setattr(tunnel, "answers", lambda _url, _path: asked.append(1) or (True if len(asked) == 1 else None))
    keeper.start()
    until(lambda: keeper.url)
    for turn in range(2, 6):
        keeper.look()
        until(lambda turn = turn: len(asked) >= turn)
    assert keeper.url == "https://quiet-fox-0.trycloudflare.com" and len(program.runs()) == 1


def test_the_address_counts_only_once_requests_come_through(program, keeper, monkeypatch):
    through = threading.Event()
    asked = []
    monkeypatch.setattr(tunnel, "answers", lambda _url, _path: asked.append(1) or through.is_set())
    keeper.start()
    until(lambda: len(asked) > 3)
    assert keeper.url is None and keeper.heard == []
    through.set()
    until(lambda: keeper.url)


def test_a_refusal_for_asking_too_often_waits_long(program, keeper):
    program.plan("busy")
    keeper.start()
    until(lambda: keeper.error)
    time.sleep(0.3)
    assert keeper.error == "tunnel_busy" and len(program.runs()) == 1
    # Another network is another matter.
    program.plan("busy", "holds")
    keeper.look()
    until(lambda: keeper.url)


def test_switching_off_while_it_opens_leaves_nothing_behind(program, keeper, monkeypatch):
    monkeypatch.setattr(tunnel, "answers", lambda _url, _path: False)
    keeper.start()
    until(lambda: keeper._tunnel is not None and keeper._tunnel.ready)
    opening = keeper._tunnel
    keeper.stop()
    keeper._thread.join(10)
    assert not keeper._thread.is_alive() and not opening.is_running()
    assert keeper.heard == [] and len(program.runs()) == 1


@pytest.mark.parametrize(
    ("status", "said"), [(404, True), (530, False), (502, False), (None, None)]
)
def test_only_the_gates_own_answer_counts(monkeypatch, status, said):
    monkeypatch.setattr(ct, "_edge_addresses", lambda: ["2606::1", "104.16.0.1"])
    sent = []

    class Line:
        def __enter__(self):
            return self

        def __exit__(self, *_):
            return False

        def sendall(self, data):
            sent.append(data)

    def connect(address, timeout):
        if status is None or ":" in address[0]:
            raise OSError("no way there")
        return Line()

    monkeypatch.setattr(tunnel.socket, "create_connection", connect)
    monkeypatch.setattr(
        tunnel.ssl, "create_default_context",
        lambda: SimpleNamespace(wrap_socket = lambda raw, server_hostname: raw),
    )
    monkeypatch.setattr(
        tunnel.http.client, "HTTPResponse",
        lambda _line, method: SimpleNamespace(begin = lambda: None, status = status),
    )
    assert tunnel.answers("https://quiet-fox.trycloudflare.com", gate.PATH) is said
    if status:
        assert sent[0].startswith(b"POST /b/1 HTTP/1.1\r\nHost: quiet-fox.trycloudflare.com\r\n")


def test_the_switch_opens_the_gate_and_closes_it(program, monkeypatch):
    """With the real gate on a real port, as the tunnel program would reach it."""
    import urllib.error
    import urllib.request

    cut = []
    monkeypatch.setattr(link, "cut", lambda *_a, **how: cut.append(how))
    hosts = []

    class Host:
        address = "iroh://abc"
        online = False

        def __init__(self, key, port):
            self.port = port
            assert key == b"own key"

        def start(self):
            hosts.append(self)

        def stop(self):
            hosts.remove(self)

    monkeypatch.setattr(link.direct, "available", lambda: True)
    monkeypatch.setattr(link.direct, "own_key", lambda: b"own key")
    monkeypatch.setattr(link.direct, "Host", Host)
    loop = asyncio.new_event_loop()
    turning = threading.Thread(target = loop.run_forever, daemon = True)
    turning.start()
    app = SimpleNamespace(state = SimpleNamespace(lan_access_loop = None))
    try:
        link.start_tunnel(app)
        until(lambda: link.status()["tunnel"]["error"] == "server_starting")
        app.state.lan_access_loop = loop
        until(lambda: link.status()["tunnel"]["state"] == "on")
        assert link.status()["tunnel"] == {"state": "on", "error": None, "fetching": False, "direct": False}
        assert link.addresses() == ["https://quiet-fox-0.trycloudflare.com"]
        assert link.told_to_device()["direct"] == "iroh://abc"
        link.start_tunnel(app)
        assert len(hosts) == 1
        assert cut == [{"listening": True}]
        port = program.runs()[0].split()[1].rsplit(":", 1)[1]
        assert hosts[0].port() == int(port)
        hosts[0].online = True
        with monkeypatch.context() as broken:
            broken.setattr(tunnel.Keeper, "state", "off")
            broken.setattr(link._tunnel, "error", "tunnel_lost")
            assert link.status()["tunnel"] == {"state": "on", "error": None, "fetching": False, "direct": True}
        with pytest.raises(urllib.error.HTTPError) as refused:
            urllib.request.urlopen(f"http://127.0.0.1:{port}{gate.PATH}", data = b"", timeout = 5)
        assert refused.value.code == 404
        with pytest.raises(urllib.error.HTTPError) as refused:
            urllib.request.urlopen(f"http://127.0.0.1:{port}/api/health", timeout = 5)
        assert refused.value.code == 404
        kept = link._tunnel
        link.stop_tunnel()
        kept._thread.join(10)
        assert link.status()["tunnel"]["state"] == "off" and "tunnel" not in link._servers
        assert link.addresses() == [] and hosts == []
        assert "direct" not in link.told_to_device()
    finally:
        link.stop_tunnel()
        time.sleep(0.3)
        loop.call_soon_threadsafe(loop.stop)
        turning.join(5)
