# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Draws every picture of Taude's logo and of the bat, for the window, the setup files, the browser and the phone.

    python brand/make.py          (needs Pillow and Node)

The logo is a smug face with a mask over its eyes, one of them half closed. It stands for the app on the outside. The
bat lives inside the app; his drawing is studio/frontend/src/assets/bat.js.
"""

import json
import math
import subprocess
from io import BytesIO
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
FRONT, TAURI = ROOT / "studio/frontend", ROOT / "studio/src-tauri"
PHONE = ROOT / "android/app/src/main/res/drawable"
RED, BLACK, WHITE, NIGHT = "#FF1420", "#0B0A0D", "#FFFFFF", "#17151A"

# On a grid of 16: left, top, right, bottom.
GRID = 16
MASK = (0, 3, 16, 9)
EYES = [(2, 6, 6, 8), (10, 4, 14, 8)]
MOUTH = [(4, 12, 11, 13), (11, 11, 12, 12), (12, 10, 13, 11)]
TOOTH = (8, 12, 9, 13)
# The corners of the tile, on a grid of 1024.
TILE = (
    "M350.17 0L673.83 0C774.66 0 825.08 0 879.34 17.16C938.6 38.73 985.27 85.4 1006.84 144.66C1024 198.92 1024 249.34 1024 350.17"
    "L1024 673.83C1024 774.66 1024 825.08 1006.84 879.34C985.27 938.6 938.6 985.27 879.34 1006.84C825.08 1024 774.66 1024 673.83 1024"
    "L350.17 1024C249.34 1024 198.92 1024 144.66 1006.84C85.4 985.27 38.73 938.6 17.16 879.34C0 825.08 0 774.66 0 673.83"
    "L0 350.17C0 249.34 0 198.92 17.16 144.66C38.73 85.4 85.4 38.73 144.66 17.16C198.92 0 249.34 0 350.17 0Z"
)
# The name in blocks: width of the letter, then x, y from the foot line, width and height of its strokes.
LETTERS = {
    "t": (6, (1, 0, 2, 11), (0, 6, 5, 2), (1, 0, 4, 2)),
    "a": (6, (0, 6, 6, 2), (4, 0, 2, 8), (0, 3, 4, 2), (0, 0, 2, 5), (0, 0, 4, 2)),
    "u": (6, (0, 0, 2, 8), (4, 0, 2, 8), (0, 0, 6, 2)),
    "d": (6, (0, 0, 2, 8), (0, 0, 6, 2), (0, 6, 6, 2), (4, 0, 2, 11)),
    "e": (6, (0, 0, 2, 8), (0, 0, 6, 2), (0, 6, 6, 2), (4, 3, 2, 5), (0, 3, 6, 1.5)),
}
FINE = 8


def outline() -> list[tuple[float, float]]:
    """The tile's edge as points on its grid of 1024."""
    points, now = [], (0.0, 0.0)
    for part in TILE.replace("Z", "").replace("L", "|L").replace("C", "|C").replace("M", "|M").split("|")[1:]:
        numbers = [float(n) for n in part[1:].split()]
        if part[0] == "C":
            a, b, c, d = now, tuple(numbers[:2]), tuple(numbers[2:4]), tuple(numbers[4:])
            for step in range(1, 25):
                t = step / 24
                points.append(tuple((1 - t) ** 3 * a[i] + 3 * (1 - t) ** 2 * t * b[i] + 3 * (1 - t) * t * t * c[i] + t**3 * d[i] for i in (0, 1)))
        else:
            points.append(tuple(numbers))
        now = points[-1]
    return points


def rounded(size: int) -> Image.Image:
    """The tile's shape as a mask."""
    fine = max(FINE, 2048 // size)
    mask = Image.new("L", (size * fine, size * fine))
    ImageDraw.Draw(mask).polygon([(x * size * fine / 1024, y * size * fine / 1024) for x, y in outline()], fill = 255)
    return mask.resize((size, size), Image.Resampling.BOX)


def tile(size: int, corners: bool = True) -> Image.Image:
    """The app's icon. In small ones every edge lies on a whole pixel and the smile keeps its steps."""
    fine = 1 if size <= 64 else FINE
    big = Image.new("RGBA", (size * fine, size * fine), RED)
    draw = ImageDraw.Draw(big)
    unit = big.width / GRID

    def down(edge: float) -> int:
        return math.ceil(edge * unit - 0.5)

    def up(edge: float) -> int:
        return math.floor(edge * unit + 0.5)

    def paint(shape: tuple[int, int, int, int], colour: str) -> None:
        draw.rectangle((shape[0], shape[1], shape[2] - 1, shape[3] - 1), fill = colour)

    paint(tuple(down(edge) for edge in MASK), BLACK)
    for eye in EYES:
        paint(tuple(down(edge) for edge in eye), WHITE)
    # From the corner of the mouth backwards, in blocks of one size.
    block, corner, foot = up(1), MOUTH[-1][2], MOUTH[0][3]
    for x0, y0, x1, y1 in MOUTH:
        right, bottom = up(corner) - (corner - x1) * block, up(foot) - (foot - y1) * block
        paint((up(x0) if x1 - x0 > 1 else right - block, bottom - block, right, bottom), BLACK)
    paint((up(TOOTH[0]), up(foot) - block, up(TOOTH[0]) + block, up(foot)), WHITE)
    image = big.resize((size, size), Image.Resampling.BOX)
    if corners:
        image.putalpha(rounded(size))
    return image


def alone(size: int, colour: str) -> Image.Image:
    """One colour with the eyes and the tooth cut out, for menu bars."""
    block = size // GRID
    left, top = (size - GRID * block) // 2, (size - (MASK[1] + MOUTH[0][3]) * block) // 2
    shape = Image.new("L", (size, size))
    draw = ImageDraw.Draw(shape)
    for shapes, seen in (([MASK, *MOUTH], 255), ([*EYES, TOOTH], 0)):
        for x0, y0, x1, y1 in shapes:
            draw.rectangle((left + x0 * block, top + y0 * block, left + x1 * block - 1, top + y1 * block - 1), fill = seen)
    image = Image.new("RGBA", (size, size), colour)
    image.putalpha(shape)
    return image


def name(height: int, colour: str) -> Image.Image:
    """"taude" in blocks, ``height`` pixels from the foot line to the top of the t."""
    unit = height * FINE / 11
    width = sum(LETTERS[letter][0] for letter in "taude") + 0.2 + 1.4 * 3
    big = Image.new("RGBA", (round(width * unit), height * FINE))
    draw, x = ImageDraw.Draw(big), 0.0
    for letter in "taude":
        wide, *strokes = LETTERS[letter]
        for a, b, w, h in strokes:
            draw.rectangle(((x + a) * unit, (11 - b - h) * unit, (x + a + w) * unit - 1, (11 - b) * unit - 1), fill = colour)
        x += wide + (0.2 if letter == "t" else 1.4)
    return big.resize((round(big.width / FINE), height), Image.Resampling.BOX)


def bat(wanted: list[tuple[str, float, bool, bool]]) -> list[tuple[list, list[str]]]:
    """His blocks and colours for each (act, seconds, evil, on a dark page)."""
    script = (
        f"import {{blocks, palette}} from {json.dumps((FRONT / 'src/assets/bat.js').as_uri())};"
        f"console.log(JSON.stringify({json.dumps(wanted)}.map(([a, t, e, d]) => [blocks(a, t, e), palette(d)])))"
    )
    return json.loads(subprocess.run(["node", "--input-type=module", "-e", script], capture_output = True, text = True, check = True).stdout)


def paint(image: Image.Image, drawing: tuple[list, list[str]], left: int, top: int, block: int) -> None:
    draw = ImageDraw.Draw(image)
    for x, y, w, h, colour in drawing[0]:
        draw.rectangle((left + x * block, top + y * block, left + (x + w) * block - 1, top + (y + h) * block - 1), fill = drawing[1][colour])


def save(image: Image.Image, path: Path, **how) -> None:
    path.parent.mkdir(parents = True, exist_ok = True)
    image.save(path, **how)


# Name: act, moment, evil, and the middle of his head in blocks from the top left of the stage.
AVATARS = {
    "hello": ("idle", 0, False, 48, 37), "smile": ("done", 3.3, False, 48, 37), "look": ("idle", 1.5, False, 47, 37),
    "yawn": ("idle", 4.55, False, 48, 37), "typing": ("work", 0.3, False, 35, 37), "peek": ("oops", 2.3, False, 48, 40),
    "sorry": ("oops", 3.45, False, 48, 40), "startled": ("oops", 0.25, False, 48, 33), "asleep": ("sleep", 0, False, 48, 29),
    "evil-hello": ("idle", 0, True, 48, 38), "evil-smile": ("done", 3.3, True, 48, 38), "evil-look": ("idle", 2.5, True, 49, 38),
    "evil-yawn": ("idle", 4.55, True, 48, 38), "evil-typing": ("work", 0.3, True, 35, 38), "evil-peek": ("oops", 2.3, True, 48, 41),
    "evil-sorry": ("oops", 3.45, True, 48, 41), "evil-startled": ("oops", 0.25, True, 48, 33), "evil-asleep": ("sleep", 0, True, 48, 28),
}  # fmt: skip


def bats() -> None:
    folder = FRONT / "public/bat"
    drawings = bat([(act, at, evil, not evil) for act, at, evil, *_ in AVATARS.values()])
    for (title, (_, _, evil, x, y)), drawing in zip(AVATARS.items(), drawings):
        image = Image.new("RGB", (28 * 8, 28 * 8), "#F3E2D6" if evil else "#2B2730")
        paint(image, drawing, (14 - x) * 8, (14 - y) * 8, 8)
        save(image, folder / f"{title}.webp", lossless = True)
    save(Image.open(folder / "hello.webp").resize((112, 112), Image.Resampling.BOX), FRONT / "src/assets/mascot-fallback.webp", lossless = True)


def browser() -> None:
    public = FRONT / "public"
    save(tile(180, corners = False), public / "apple-touch-icon.png", optimize = True)
    for title, size in (("favicon", 96), ("circle-logo-small", 128), ("pwa-192", 192), ("rounded-512", 512), ("rounded", 512)):
        save(tile(size), public / f"{title}.png", optimize = True)
    # The name is set beside the icon where a PDF of a chat ends.
    word = Image.new("RGBA", (420, 130))
    word.alpha_composite(tile(106), (0, 12))
    word.alpha_composite(name(82, "#17151A"), (136, 24))
    save(word, ROOT / "studio/backend/assets/pdf/wordmark.png", optimize = True)


def window() -> None:
    icons = TAURI / "icons"
    for title, size in (("icon", 1024), ("128x128", 128), ("128x128@2x", 256), ("32x32", 32), ("tray-icon-color", 32)):
        save(tile(size), icons / f"{title}.png", optimize = True)
    for size in (16, 22, 24, 32, 48, 64, 96, 128, 256, 512):
        save(tile(size), icons / f"linux/{size}x{size}.png", optimize = True)
    sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
    drawn = [tile(size) for size in sizes]
    save(drawn[-1], icons / "icon.ico", sizes = [(size, size) for size in sizes], append_images = drawn[:-1])
    save(alone(36, "#FFFFFF"), icons / "tray-icon-dark.png", optimize = True)
    save(alone(36, "#000000"), icons / "tray-icon-light.png", optimize = True)
    save(alone(36, "#000000"), icons / "tray-icon@2x.png", optimize = True)

    # macOS keeps a margin around every icon.
    def dock(size: int) -> Image.Image:
        inner = round(size * 824 / 1024)
        image = Image.new("RGBA", (size, size))
        image.alpha_composite(tile(inner), ((size - inner) // 2, (size - inner) // 2))
        return image

    for size in (32, 128):
        save(dock(size), icons / f"macos/{size}x{size}.png", optimize = True)
    kinds = {b"ic07": 128, b"ic08": 256, b"ic09": 512, b"ic10": 1024, b"ic11": 32, b"ic12": 64, b"ic13": 256, b"ic14": 512}
    parts = b""
    for kind, size in kinds.items():
        png = BytesIO()
        dock(size).save(png, "PNG", optimize = True)
        parts += kind + (len(png.getvalue()) + 8).to_bytes(4, "big") + png.getvalue()
    (icons / "icon.icns").write_bytes(b"icns" + (len(parts) + 8).to_bytes(4, "big") + parts)

    header = Image.new("RGBA", (300, 114), "#FFFFFF")
    header.alpha_composite(tile(64), (64, 25))
    header.alpha_composite(name(46, "#17151A"), (146, 32))
    save(header.convert("RGB"), TAURI / "windows/branding/nsis-header.bmp")
    side = Image.new("RGB", (328, 628), NIGHT)
    [flying] = bat([("fly", 0.1, False, True)])
    paint(side, flying, (328 - 96 * 5) // 2, 210, 5)
    save(side, TAURI / "windows/branding/nsis-sidebar.bmp")


def part(top: int, bottom: int) -> str:
    """What lies between two rows of the tile, as a path on its grid of 1024."""
    points = outline()
    for limit, side in ((top, 1), (bottom, -1)):
        kept = []
        for (x0, y0), (x1, y1) in zip(points[-1:] + points[:-1], points):
            if ((y0 - limit) * side >= 0) != ((y1 - limit) * side >= 0):
                kept.append((x0 + (x1 - x0) * (limit - y0) / (y1 - y0), limit))
            if (y1 - limit) * side >= 0:
                kept.append((x1, y1))
        points = kept
    return "M" + "L".join(f"{x:.1f},{y:.1f}" for x, y in points) + "Z"


def parts() -> tuple[str, str]:
    """The red of the tile and the mask across it. The red stops under the mask, so none shows beside it."""
    top, bottom = (row * 1024 // GRID for row in (MASK[1], MASK[3]))
    return part(0, top + 8) + part(bottom - 8, 1024), part(top, bottom)


def boxes(shapes: list) -> str:
    return "".join(f"M{x0},{y0}H{x1}V{y1}H{x0}Z" for x0, y0, x1, y1 in shapes)


def svg() -> None:
    red, mask = parts()
    (ROOT / "brand/logo.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024"><path fill="{RED}" d="{red}"/><path fill="{BLACK}" d="{mask}"/>'
        f'<g transform="scale({1024 // GRID})"><path fill="{BLACK}" d="{boxes(MOUTH)}"/><path fill="{WHITE}" d="{boxes([*EYES, TOOTH])}"/></g></svg>\n',
        encoding = "utf8", newline = "\n",
    )  # fmt: skip


def phone() -> None:
    note = (
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- SPDX-License-Identifier: AGPL-3.0-only -->\n'
        "<!-- Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0 -->\n<!-- Written by brand/make.py -->\n"
    )

    def path(data: str, colour: str, more: str = "") -> str:
        return f'<path android:fillColor="{colour}"{more} android:pathData="{data}" />'

    def drawing(title: str, size: int, view: int, unit: float, inside: str, under: str = "") -> None:
        """``unit`` is the size of one block."""
        edge = view / 2 - GRID / 2 * unit
        group = (
            f'    <group android:translateX="{edge:.3f}" android:translateY="{edge:.3f}" '
            f'android:scaleX="{unit}" android:scaleY="{unit}">\n        {inside}\n    </group>\n'
        )
        PHONE.joinpath(f"{title}.xml").write_text(
            f'{note}<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp" '
            f'android:viewportWidth="{view}" android:viewportHeight="{view}">\n{under}{group if inside else ""}</vector>\n',
            encoding = "utf8", newline = "\n",
        )  # fmt: skip

    face = f'{path(boxes(MOUTH), BLACK)}\n        {path(boxes([*EYES, TOOTH]), WHITE)}'
    # One colour: the eyes and the tooth are holes.
    holes = ' android:fillType="evenOdd"'
    # Launchers cut the icon to a circle 66 to 72 wide at the least. The mask runs from edge to edge behind it.
    block = 4.1
    top, bottom = (54 + (row - GRID / 2) * block for row in (MASK[1], MASK[3]))
    wide = (-GRID, MASK[1], 2 * GRID, MASK[3])
    drawing("icon_back", 108, 108, block, "", f'    {path("M0,0h108v108h-108z", RED)}\n    {path(f"M0,{top:.2f}H108V{bottom:.2f}H0Z", BLACK)}\n')
    drawing("icon_front", 108, 108, block, face)
    drawing("icon_plain", 108, 108, block, path(boxes([wide, *EYES, *MOUTH, TOOTH]), WHITE, holes))
    drawing("sign", 24, 24, 1.375, path(boxes([MASK, *EYES, *MOUTH, TOOTH]), WHITE, holes))
    red, mask = parts()
    under = (
        '    <group android:translateX="51.2" android:translateY="51.2" android:scaleX="0.0875" android:scaleY="0.0875">\n'
        f"        {path(red, RED)}\n        {path(mask, BLACK)}\n    </group>\n"
    )
    drawing("face", 288, 192, 5.6, face, under)


def banner(wide: int, high: int, letters: int, block: int) -> Image.Image:
    """The name across a light and a dark half, with the good bat on one side and the evil one on the other."""
    left, right = "#F4F1EC", NIGHT
    picture, half = Image.new("RGB", (wide, high), left), Image.new("L", (wide, high))
    dark, light = name(letters, BLACK), name(letters, "#FFF9F3")
    at = ((wide - dark.width) // 2, (high - letters) // 2)
    # In steps above and below the name. Across it the edge is straight and runs through the open middle of the u.
    step, draw, middle = high // 24, ImageDraw.Draw(half), at[0] + round(16.6 * letters / 11)
    draw.rectangle((middle, at[1], wide, at[1] + letters - 1), fill = 255)
    for row in range(24):
        draw.rectangle((middle + (row + 1) * step, at[1] - (row + 1) * step, wide, at[1] - row * step - 1), fill = 255)
        draw.rectangle((middle - (row + 1) * step, at[1] + letters + row * step, wide, at[1] + letters + (row + 1) * step - 1), fill = 255)
    picture.paste(right, (0, 0), half)
    for word, shown in ((dark, half.point(lambda value: 255 - value)), (light, half)):
        layer = Image.new("RGBA", picture.size)
        layer.paste(word, at)
        alpha = ImageChops.multiply(layer.getchannel("A"), shown)
        picture.paste(layer.convert("RGB"), (0, 0), alpha)
    good, evil = bat([("fly", 0.1, False, False), ("fly", 0.1, True, True)])
    between = (wide - dark.width) // 2
    top = high // 2 - 43 * block
    paint(picture, good, between // 2 - 48 * block, top, block)
    paint(picture, evil, wide - between // 2 - 48 * block, top, block)
    return picture


def readme() -> None:
    save(banner(2560, 720, 260, 9), ROOT / "docs/images/banner.webp", lossless = True)
    save(banner(1280, 640, 150, 5), ROOT / "docs/images/social.png", optimize = True)


if __name__ == "__main__":
    bats()
    browser()
    window()
    svg()
    phone()
    readme()
    print("drawn")
