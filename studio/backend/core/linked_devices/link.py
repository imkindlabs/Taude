# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Whether devices can reach this computer, and how: over the same Wi-Fi, and, when the owner turns it
on, from anywhere through a tunnel. Both lead to the gate and to nothing else."""

from __future__ import annotations

import asyncio
import ipaddress
import socket
import sys
import threading
from typing import Any, Optional

from core.linked_devices.gate import DeviceGate, cut
from loggers import get_logger

logger = get_logger(__name__)

SETTING = "linked_devices"
PORTS = (8461, 18461, 28461)
KEEP_IDLE_SECONDS = 75
_START_SECONDS = 10.0
_TUNNEL_SECONDS = 60.0
_MOVED_SECONDS = 20.0

_lock = threading.RLock()
_servers: dict[str, tuple[Any, Any, tuple, DeviceGate]] = {}
_port: Optional[int] = None
_addresses: list[str] = []
_wanted: list[str] = []
_error: Optional[str] = None
_tunnel: Any = None
_tunnel_error: Optional[str] = None
_tunnel_starting = False
_linked: list[dict] = []
_watching: Optional[threading.Event] = None


def saved() -> dict:
    from storage.studio_db import get_app_setting

    value = get_app_setting(SETTING, None)
    value = value if isinstance(value, dict) else {}
    return {"on": value.get("on") is True, "away": value.get("away") is True}


def _save(**changes: bool) -> dict:
    from storage.studio_db import upsert_app_settings

    value = {**saved(), **changes}
    upsert_app_settings({SETTING: value})
    return value


def computer_name() -> str:
    from core.device_name import device_name
    return device_name() or socket.gethostname() or "Computer"


def platform_name() -> str:
    return {"win32": "windows", "darwin": "mac"}.get(sys.platform, "linux")


def _note_linked(device: dict) -> None:
    with _lock:
        _linked.append({key: device[key] for key in ("id", "name", "model")})
        del _linked[:-20]


def linked_since(count: int) -> list[dict]:
    with _lock:
        return _linked[count:]


def linked_count() -> int:
    with _lock:
        return len(_linked)


# --- This Wi-Fi ----------------------------------------------------------------------------------


def _serve(app: Any, loop: Any, name: str, gate: DeviceGate, sockets: list) -> None:
    from lan_access import _listener_config, _wait_until

    import uvicorn

    host, port = sockets[0].getsockname()[:2]
    config = _listener_config(gate, host, port)
    # Longer than a device keeps an idle connection, so it never asks on one that was just closed here.
    config.timeout_keep_alive = KEEP_IDLE_SECONDS
    server = uvicorn.Server(config)
    server.install_signal_handlers = lambda: None  # type: ignore[method-assign]
    future = asyncio.run_coroutine_threadsafe(server.serve(sockets = sockets), loop)
    if not _wait_until(lambda: server.started or future.done(), _START_SECONDS) or not server.started:
        server.should_exit = True
        future.cancel()
        for sock in sockets:
            sock.close()
        raise RuntimeError("listener_start_failed")
    _servers[name] = (server, future, tuple(sockets), gate)


def _bind(addresses: list[str]) -> tuple[list, list[str], int]:
    from lan_access import _bind_listener

    for port in PORTS:
        sockets, bound = [], []
        for address in addresses:
            try:
                sockets.append(_bind_listener(address, port))
                bound.append(address)
            except OSError as exc:
                logger.info("Linked devices: %s:%s is not free (%s)", address, port, exc)
        if sockets:
            return sockets, bound, port
    raise RuntimeError("bind_failed")


def start(app: Any) -> None:
    """Open the door on this computer's network addresses. Asking twice is fine."""
    global _port, _addresses, _wanted, _error

    from lan_access import detect_lan_addresses

    with _lock:
        if "wifi" in _servers:
            return
        loop = getattr(app.state, "lan_access_loop", None)
        if loop is None or loop.is_closed() or not loop.is_running():
            _error = "server_starting"
            return
        _error = None
        try:
            addresses = [a for a in detect_lan_addresses() if not _is_public(a)]
            if not addresses:
                raise RuntimeError("no_network")
            sockets, bound, port = _bind(addresses)
            _serve(app, loop, "wifi", DeviceGate(app, _note_linked), sockets)
            # What was asked for, not what was free: a taken address must not restart it forever.
            _port, _addresses, _wanted = port, bound, addresses
            _watch(app)
        except RuntimeError as exc:
            _error = str(exc)
            logger.warning("Linked devices could not open on the network: %s", exc)


def _is_public(address: str) -> bool:
    try:
        return ipaddress.ip_address(address).is_global
    except ValueError:
        return True


def _stop_server(name: str) -> None:
    held = _servers.pop(name, None)
    if held is None:
        return
    server, _future, sockets, door = held
    server.should_exit = True
    # A server that stops still waits for what it is answering, and a phone listens for hours.
    cut(door = door)
    for sock in sockets:
        try:
            sock.close()
        except OSError:
            pass


def _watch(app: Any) -> None:
    """Follow the computer to another Wi-Fi while the line is on."""
    global _watching

    if _watching is not None:
        return
    stopped = _watching = threading.Event()

    def look() -> None:
        while not stopped.wait(_MOVED_SECONDS):
            try:
                refresh_addresses(app)
            except Exception:  # noqa: BLE001 - tries again
                logger.warning("Linked devices: could not read the addresses", exc_info = True)

    threading.Thread(target = look, name = "linked-devices-network", daemon = True).start()


def stop() -> None:
    global _port, _addresses, _error, _watching

    stop_tunnel()
    with _lock:
        if _watching is not None:
            _watching.set()
            _watching = None
        _stop_server("wifi")
        _port, _addresses, _error = None, [], None


# --- From anywhere -------------------------------------------------------------------------------


def start_tunnel(app: Any) -> None:
    """Runs on its own thread: the first time it fetches the tunnel program."""
    global _tunnel_starting, _tunnel_error

    with _lock:
        if _tunnel is not None or _tunnel_starting:
            return
        _tunnel_starting, _tunnel_error = True, None
    threading.Thread(
        target = _open_tunnel, args = (app,), name = "linked-devices-tunnel", daemon = True
    ).start()


def _open_tunnel(app: Any) -> None:
    global _tunnel, _tunnel_starting, _tunnel_error

    from cloudflare_tunnel import CloudflareTunnel, ensure_cloudflared
    from lan_access import _bind_listener

    tunnel = None
    try:
        binary = ensure_cloudflared()
        if not binary:
            raise RuntimeError("no_tunnel_program")
        loop = getattr(app.state, "lan_access_loop", None)
        if loop is None:
            raise RuntimeError("server_starting")
        with _lock:
            if "tunnel" not in _servers:
                sock = _bind_listener("127.0.0.1", 0)
                _serve(app, loop, "tunnel", DeviceGate(app, _note_linked).via("away"), [sock])
            port = _servers["tunnel"][2][0].getsockname()[1]
        # Only sealed requests get past the gate, so this one does not pause tools as a public
        # address of the whole server does.
        tunnel = CloudflareTunnel(port, binary, origin_host = "127.0.0.1", opens_server = False)
        tunnel.start()
        if not tunnel.wait_for_ready(_TUNNEL_SECONDS):
            raise RuntimeError("tunnel_failed")
        with _lock:
            if not _tunnel_starting:
                raise RuntimeError("stopped")
            _tunnel = tunnel
            tunnel = None
    except Exception as exc:  # noqa: BLE001 - shown in Settings
        code = str(exc) if isinstance(exc, RuntimeError) else "tunnel_failed"
        logger.warning("Linked devices: no tunnel (%s)", exc)
        with _lock:
            _tunnel_error = None if code == "stopped" else code
            _stop_server("tunnel")
    finally:
        with _lock:
            _tunnel_starting = False
        if tunnel is not None:
            tunnel.stop()


def stop_tunnel() -> None:
    global _tunnel, _tunnel_error, _tunnel_starting

    with _lock:
        tunnel, _tunnel = _tunnel, None
        _tunnel_error, _tunnel_starting = None, False
        _stop_server("tunnel")
    if tunnel is not None:
        tunnel.stop()


# --- Both ----------------------------------------------------------------------------------------


def turn(app: Any, *, on: Optional[bool] = None, away: Optional[bool] = None) -> dict:
    changes = {}
    if on is not None:
        changes["on"] = on
    if away is not None:
        changes["away"] = away
    want = _save(**changes)
    if want["on"]:
        start(app)
        if want["away"]:
            start_tunnel(app)
        else:
            stop_tunnel()
    else:
        from core.linked_devices import pairing

        pairing.end()
        stop()
    return status()


def resume(app: Any) -> None:
    """At launch: as it was left."""
    try:
        want = saved()
        if want["on"]:
            start(app)
            if want["away"]:
                start_tunnel(app)
    except Exception:  # noqa: BLE001 - never keep the app from starting
        logger.warning("Linked devices could not start", exc_info = True)


def refresh_addresses(app: Any) -> None:
    """A laptop that changed Wi-Fi has a new address: move the door there."""
    from lan_access import detect_lan_addresses

    with _lock:
        if "wifi" not in _servers and not saved()["on"]:
            return
        now = [a for a in detect_lan_addresses() if not _is_public(a)]
        if now and set(now) != set(_wanted):
            _stop_server("wifi")
            start(app)


def addresses() -> list[str]:
    """Where to reach the gate, the nearest first."""
    with _lock:
        near = [f"http://{address}:{_port}" for address in _addresses] if _port else []
        far = [_tunnel.url] if _tunnel is not None and _tunnel.url else []
    return near + far


def told_to_device() -> dict:
    """What a device keeps besides its key. Sent again with every ``me``, as addresses change."""
    return {"computer": computer_name(), "addresses": addresses()}


def status() -> dict:
    want = saved()
    with _lock:
        wifi = "wifi" in _servers
        away = "on" if _tunnel is not None else "starting" if _tunnel_starting else "off"
        return {
            "on": want["on"],
            "away": want["away"],
            "wifi": {"state": "on" if wifi else "off", "error": _error, "port": _port,
                     "addresses": list(_addresses)},
            "tunnel": {"state": away, "error": _tunnel_error},
            "computer": computer_name(),
        }
