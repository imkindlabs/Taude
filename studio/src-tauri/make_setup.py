# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Makes the setup file that other people download, for the system it runs on.

    python studio/src-tauri/make_setup.py
    python studio/src-tauri/make_setup.py --universal     on a Mac: one file for Apple and Intel processors

Compilers write the paths of the sources into what they build, and with them the name of whoever builds it. So the
libraries come from a folder of their own, and a result that still names the user folder is thrown away."""

import os
import shutil
import subprocess
import sys
from pathlib import Path

import pack_server

HERE = Path(__file__).resolve().parent
# Both halves have to be there: rustup target add aarch64-apple-darwin x86_64-apple-darwin
UNIVERSAL = ["--target", "universal-apple-darwin"] if sys.platform == "darwin" and "--universal" in sys.argv else []
BUILT = HERE / "target" / (UNIVERSAL[-1] if UNIVERSAL else "") / "release"
BUNDLES = {"win32": "nsis", "darwin": "app,dmg"}.get(sys.platform, "deb,appimage")


def run(command: str, *rest: str, cwd: Path, env: "dict[str, str] | None" = None) -> None:
    # npm and npx are .cmd files on Windows, which only start by their full name.
    subprocess.run([shutil.which(command) or command, *rest], cwd=cwd, env=env, check=True)


def names_the_user_folder(data: bytes, home: "Path | None" = None) -> bool:
    folder = str(home or Path.home())
    lowered = data.lower()
    return any(
        spelling.lower().encode(encoding) in lowered
        for spelling in {folder, folder.replace("\\", "/"), folder.replace("\\", "\\\\")}
        for encoding in ("utf-8", "utf-16-le")
    )


def main() -> None:
    shutil.rmtree(BUILT / "bundle", ignore_errors=True)
    run("npm", "run", "build", cwd=HERE.parent / "frontend")
    pack_server.main()
    libraries = HERE / "target" / "libraries"
    libraries.mkdir(parents=True, exist_ok=True)
    # The installer's template belongs to one version of the tool, the one that is locked in studio/package-lock.json.
    run("npm", "ci", cwd=HERE.parent)
    run("npx", "tauri", "build", "--bundles", BUNDLES, *UNIVERSAL, cwd=HERE, env={**os.environ, "CARGO_HOME": str(libraries)})
    program = BUILT / ("taude.exe" if sys.platform == "win32" else "taude")
    packed = next((HERE / "server").glob("*.whl"))
    for file in (program, packed):
        if names_the_user_folder(file.read_bytes()):
            shutil.rmtree(BUILT / "bundle", ignore_errors=True)
            raise SystemExit(f"{file.name} names your user folder. Move the source out of that folder and try again.")
    for file in sorted((BUILT / "bundle").glob("*/*")):
        if file.is_file():
            print(f"{file}  {file.stat().st_size / 1e6:.0f} MB")


if __name__ == "__main__":
    main()
