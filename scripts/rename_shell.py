#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Put this app's name into the desktop shell's sentences.

The interface is renamed at build time (studio/frontend/vite-plugin-brand.ts). Rust has no such step, so
run this after changing the name in studio/frontend/src/config/brand.ts, or after merging upstream:

    python scripts/rename_shell.py [old name, default Unsloth]
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SHELL = ROOT / "studio/src-tauri"
# Compared with text from the server or the interface, so it has to stay the same on both sides.
KEEP = ("Unsloth UI Backend", "this address is Unsloth's own", "Unsloth optimized")


def brand_name() -> str:
    text = (ROOT / "studio/frontend/src/config/brand.ts").read_text(encoding = "utf-8")
    return re.search(r'BRAND_NAME = "([^"]+)"', text)[1]


def rename(line: str, old: str, new: str) -> str:
    if line.lstrip().startswith("//") or any(kept in line for kept in KEEP):
        return line
    # A name inside a sentence, never one inside a path, identifier or file name.
    if new[0].upper() not in "AEIOU":
        line = re.sub(rf"\b([Aa])n (?={old}\b)", r"\1 ", line)
    return re.sub(rf"(?<![\w\\/.\-]){old}(?![\w\\/\-]|\.\w)", new, line)


def main() -> None:
    old, new = (sys.argv[1] if len(sys.argv) > 1 else "Unsloth"), brand_name()
    changed = 0
    for path in sorted((SHELL / "src").rglob("*.rs")):
        text = path.read_bytes().decode("utf-8")
        result = "\n".join(rename(line, old, new) for line in text.split("\n"))
        if result != text:
            path.write_bytes(result.encode("utf-8"))
            changed += 1
    print(f"{old} -> {new}: {changed} files")


if __name__ == "__main__":
    main()
