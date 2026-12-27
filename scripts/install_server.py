# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Install this copy of Bleep's server where the desktop app looks for it.

    python scripts/install_server.py

Run it after building the interface, and again after changing the server. Close Bleep first. Chats and settings in
the same folder are kept.
"""

import argparse
import os
import shutil
import subprocess
import sys
import venv
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WITHOUT_PYTORCH = ROOT / "studio/backend/requirements/no-torch-runtime.txt"
# Kept beside the parts so the app can tell a finished install from one that stopped halfway.
WRITE_RECORD = """
import sys
from studio import install_manifest as record
if not record.write_manifest(steps_total = 1, no_torch = True):
    sys.exit("Could not write the install record.")
state = record.verify_install()
damaged = record.damaged_payload_files("unsloth", companion_names = ())
if not state["ok"] or damaged:
    sys.exit(f"The install is not complete: {state['reason'] or damaged} {state['missing'] or ''}")
"""


def main() -> int:
    parser = argparse.ArgumentParser(description = __doc__.splitlines()[0])
    # The app reads the same setting, for a copy that lives beside the usual one.
    usual = Path(os.environ.get("BLEEP_HOME") or Path.home() / ".bleep" / "studio")
    parser.add_argument("--home", type = Path, default = usual, help = "the app's data folder")
    home = parser.parse_args().home.expanduser().resolve()

    if not (ROOT / "studio/frontend/dist/index.html").is_file():
        print("Build the interface first: cd studio/frontend, npm ci, npm run build")
        return 2

    environment = home / "unsloth_studio"
    python = environment / ("Scripts/python.exe" if sys.platform == "win32" else "bin/python")
    if not python.exists():
        print(f"Creating {environment}", flush = True)
        venv.create(environment, with_pip = True)

    leftovers = [path for path in (ROOT / "build", ROOT / "unsloth.egg-info") if not path.exists()]
    try:
        subprocess.run([python, "-m", "pip", "install", f"{ROOT}[studio]"], check = True)
        # What the server needs beyond that. Some of it asks for PyTorch, which running models does not need.
        subprocess.run([python, "-m", "pip", "install", "--no-deps", "-r", WITHOUT_PYTORCH], check = True)
        # From another folder and isolated, so the installed copy is checked and not this one.
        subprocess.run([python, "-I", "-c", WRITE_RECORD], check = True, cwd = home)
    except subprocess.CalledProcessError as error:
        return error.returncode or 1
    finally:
        for path in leftovers:
            shutil.rmtree(path, ignore_errors = True)
    print(f"Bleep's server is installed in {environment}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
