# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Packs Bleep's server into the desktop app, which installs, repairs and updates itself from it.

    python studio/src-tauri/pack_server.py

The package index has Unsloth's own server under the same name, so nothing is ever fetched from there. Its files
stand in it uncompressed, because the installer around it presses them better."""

import io
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1] / "android" / "server"))

import pack  # noqa: E402


def main() -> None:
    if not (pack.SOURCE / "studio" / "frontend" / "dist" / "index.html").is_file():
        raise SystemExit("Build the window first: npm run build in studio/frontend.")
    name, wheel = pack.build(left_out=())
    target = HERE / "server"
    for old in target.glob("*.whl"):
        old.unlink()
    (target / name).write_bytes(wheel)
    with zipfile.ZipFile(io.BytesIO(wheel)) as packed:
        (target / "build.txt").write_bytes(packed.read(pack.MARK))
    print(f"{name}  {len(wheel) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
