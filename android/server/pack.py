# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Packs Bleep's server for the phone app, which puts it on a cloud machine over SSH.

    python android/server/pack.py

It is the wheel of this source tree without the window: whoever uses it there comes with an app of their own.
Its files stand in it uncompressed and the whole is pressed with xz, which makes it a third smaller. Without
the result the app builds and works all the same, and says that this build can't set up a machine."""

import base64
import csv
import hashlib
import io
import lzma
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
SOURCE = HERE.parents[1]
LEFT_OUT = ("studio/frontend/",)
# In the server itself, so it is right whatever put it there. The window compares it with the one it brings:
# two releases can have the same version number, which is that of the Unsloth they are built on.
MARK = "studio/bleep-build.txt"


def lean(wheel: Path, left_out: "tuple[str, ...]" = LEFT_OUT) -> bytes:
    """The wheel without what is left out (the window), and with a list of files that says so."""
    out, record = io.BytesIO(), io.StringIO()
    rows = csv.writer(record, lineterminator="\n")

    def put(name: str, data: bytes) -> None:
        # A fixed date: the same source gives the same file.
        part.writestr(zipfile.ZipInfo(name, (2020, 1, 1, 0, 0, 0)), data)
        digest = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).rstrip(b"=").decode("ascii")
        rows.writerow((name, f"sha256={digest}", len(data)))

    with zipfile.ZipFile(wheel) as whole, zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as part:
        listing = next(name for name in whole.namelist() if name.endswith(".dist-info/RECORD"))
        for one in sorted(whole.namelist()):
            if one == listing or one.endswith("/") or one.startswith(left_out):
                continue
            if ".dist-info/" not in one and not (SOURCE / one).exists():
                # Left in the build folder by an older build, and gone from the source since.
                continue
            put(one, whole.read(one))
        put(MARK, hashlib.sha256(record.getvalue().encode()).hexdigest()[:16].encode())
        rows.writerow((listing, "", ""))
        part.writestr(zipfile.ZipInfo(listing, (2020, 1, 1, 0, 0, 0)), record.getvalue())
    return out.getvalue()


def build(left_out: "tuple[str, ...]" = LEFT_OUT) -> "tuple[str, bytes]":
    """The wheel's name, which says the version pip goes by, and the wheel."""
    with tempfile.TemporaryDirectory() as folder:
        subprocess.run(
            [sys.executable, "-m", "pip", "wheel", "--quiet", "--no-deps", "-w", folder, str(SOURCE)], check=True
        )
        (wheel,) = Path(folder).glob("*.whl")
        return wheel.name, lean(wheel, left_out)


def main() -> None:
    target = HERE / "out" / "server"
    target.mkdir(parents=True, exist_ok=True)
    name, wheel = build()
    packed = lzma.compress(wheel, preset=9 | lzma.PRESET_EXTREME)
    for old in target.glob("*"):
        old.unlink()
    (target / f"{name}.xz").write_bytes(packed)
    print(f"{name}.xz  {len(packed) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
