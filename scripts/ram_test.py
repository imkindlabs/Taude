# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Taude's RAM test: the open window and its server must stay under 1 GB together.

Start the app, use it as you normally would, then run ``python scripts/ram_test.py``. It takes the highest of a few
readings and exits with 1 when that is over the limit. It only looks; it starts, changes and stops nothing.

Models are not counted: a llama.cpp or other model process is left out even when the server started it.
"""

import argparse
import sys
import time

import psutil

LIMIT_MB = 1000
WINDOW_NAMES = {"taude", "taude.exe"}
MODEL_NAMES = ("llama-server", "sd-server", "sd-cli", "ollama", "whisper-server")


def own_memory(process: psutil.Process) -> int:
    """Memory only this process uses, as Task Manager counts it. Shared pages would be added up many times."""
    try:
        return process.memory_full_info().uss
    except psutil.NoSuchProcess:
        return 0
    except psutil.AccessDenied:
        return process.memory_info().rss


def is_model(process: psutil.Process) -> bool:
    try:
        return process.name().lower().startswith(MODEL_NAMES)
    except psutil.Error:
        return True


def tree(root: psutil.Process) -> list[psutil.Process]:
    """The process and everything under it, without models."""
    found, queue = [], [root]
    while queue:
        process = queue.pop()
        if is_model(process):
            continue
        found.append(process)
        try:
            queue.extend(process.children())
        except psutil.Error:
            continue
    return found


def find_window() -> psutil.Process | None:
    for process in psutil.process_iter(["name"]):
        if (process.info["name"] or "").lower() in WINDOW_NAMES:
            return process
    return None


def find_server(port: int) -> psutil.Process | None:
    for connection in psutil.net_connections(kind = "tcp"):
        if connection.status == psutil.CONN_LISTEN and connection.laddr.port == port and connection.pid:
            return psutil.Process(connection.pid)
    return None


def reading(window: psutil.Process | None, server: psutil.Process) -> tuple[int, int]:
    """(window, server) in MB. The server may run under the window, so nothing is counted twice."""
    server_tree = {process.pid: process for process in tree(server)}
    window_tree = [] if window is None else [p for p in tree(window) if p.pid not in server_tree]
    total = lambda processes: round(sum(own_memory(p) for p in processes) / 2**20)  # noqa: E731
    return total(window_tree), total(server_tree.values())


def main() -> int:
    parser = argparse.ArgumentParser(description = __doc__.splitlines()[0])
    parser.add_argument("--port", type = int, default = 8888, help = "the port the app's server uses")
    parser.add_argument("--limit", type = int, default = LIMIT_MB, help = "the most MB allowed")
    parser.add_argument("--seconds", type = int, default = 10, help = "how long to watch")
    args = parser.parse_args()

    server = find_server(args.port)
    if server is None:
        print(f"Nothing is listening on port {args.port}. Start Taude first, or pass --port.")
        return 2
    window = find_window()
    if window is None:
        print("The Taude window is not open, so only the server is counted.")

    highest = (0, 0)
    for second in range(max(1, args.seconds)):
        if second:
            time.sleep(1)
        highest = max(highest, reading(window, server), key = sum)
    used = sum(highest)
    passed = used <= args.limit
    print(
        f"{'PASS' if passed else 'FAIL'}: {used} MB of {args.limit} MB "
        f"(window {highest[0]} MB, server {highest[1]} MB)"
    )
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
