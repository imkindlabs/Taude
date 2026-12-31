# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""With training off, an agent connected to /mcp isn't offered tools whose routes aren't served."""

import json
import os
import subprocess
import sys
from pathlib import Path

BACKEND = Path(__file__).resolve().parents[1]
TRAINING_TOOLS = {"datasets", "start_training", "list_training_runs", "export_model"}
ASK = """
import asyncio, json
import mcp_server
async def main():
    server = mcp_server.create_studio_mcp()
    tools = await server.list_tools()
    print(json.dumps({
        "tools": [tool.name for tool in tools],
        "prompts": [prompt.name for prompt in await server.list_prompts()],
        "text": mcp_server.INSTRUCTIONS + " ".join(tool.description or "" for tool in tools),
    }))
asyncio.run(main())
"""


def _offered(tmp_path, training: str) -> dict:
    # A process of its own: the switch is read once, when the server starts.
    env = {**os.environ, "TAUDE_TRAINING": training, "UNSLOTH_STUDIO_HOME": str(tmp_path)}
    done = subprocess.run(
        [sys.executable, "-W", "ignore", "-c", ASK],
        cwd = BACKEND,
        env = env,
        capture_output = True,
        text = True,
        timeout = 120,
    )
    assert done.returncode == 0, done.stderr[-2000:]
    return json.loads(done.stdout.strip().splitlines()[-1])


def test_training_off_offers_no_training_tools(tmp_path):
    offered = _offered(tmp_path, "0")
    assert not TRAINING_TOOLS & set(offered["tools"])
    assert {"chat", "load_model", "studio_status"} <= set(offered["tools"])
    assert offered["prompts"] == ["make_short_film"]
    assert not [name for name in TRAINING_TOOLS - {"datasets"} if name in offered["text"]]


def test_training_on_still_offers_them(tmp_path):
    assert TRAINING_TOOLS <= set(_offered(tmp_path, "1")["tools"])
