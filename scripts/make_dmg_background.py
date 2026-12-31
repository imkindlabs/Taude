#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Draws the background of the window a Mac shows for the setup file: an arrow made of blocks, from the app to
the Applications folder. Sizes and places are those of `dmg` in studio/src-tauri/tauri.macos.conf.json.

    python scripts/make_dmg_background.py
"""

import json
from pathlib import Path

from PIL import Image, ImageDraw

SHELL = Path(__file__).resolve().parents[1] / "studio" / "src-tauri"
GROUND, INK = "#F6F1EC", "#2B2730"
BLOCK = 6
ARROW = (
    "...#...",
    "...##..",
    "######.",
    "#######",
    "######.",
    "...##..",
    "...#...",
)


def draw(dmg: dict, scale: int) -> Image.Image:
    size = dmg["windowSize"]
    image = Image.new("RGB", (size["width"] * scale, size["height"] * scale), GROUND)
    pen = ImageDraw.Draw(image)
    middle = (dmg["appPosition"]["x"] + dmg["applicationFolderPosition"]["x"]) / 2
    left, top = middle - len(ARROW[0]) * BLOCK / 2, dmg["appPosition"]["y"] - len(ARROW) * BLOCK / 2
    for row, blocks in enumerate(ARROW):
        for column, block in enumerate(blocks):
            if block == "#":
                x, y = (left + column * BLOCK) * scale, (top + row * BLOCK) * scale
                pen.rectangle((x, y, x + BLOCK * scale - 1, y + BLOCK * scale - 1), fill = INK)
    return image


def pages() -> "tuple[dict, Image.Image, Image.Image]":
    dmg = json.loads((SHELL / "tauri.macos.conf.json").read_text(encoding = "utf-8"))["bundle"]["macOS"]["dmg"]
    return dmg, draw(dmg, 1), draw(dmg, 2)


def main() -> None:
    dmg, plain, sharp = pages()
    # The Finder takes the second page, of the same size on paper, on a screen with twice the dots.
    sharp.encoderinfo = {"dpi": (144, 144), "compression": "tiff_lzw"}
    target = SHELL / dmg["background"]
    plain.save(target, save_all = True, append_images = [sharp], dpi = (72, 72), compression = "tiff_lzw")
    print(target)


if __name__ == "__main__":
    main()
