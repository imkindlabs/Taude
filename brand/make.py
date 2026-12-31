# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Draws every picture of Taude's logo and of the bat, for the window, the setup files, the browser and the phone.

    python brand/make.py          (needs Pillow and Node)

The logo is half angel, half evil: a calm eye under a halo beside an angry one under a horn. It stands for the app on
the outside. The bat lives inside the app; his drawing is studio/frontend/src/assets/bat.js.
"""

import json
import subprocess
from io import BytesIO
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
FRONT, TAURI = ROOT / "studio/frontend", ROOT / "studio/src-tauri"
PHONE = ROOT / "android/app/src/main/res/drawable"
RED, CREAM, NIGHT = "#FF1420", "#FFF4EA", "#17151A"

# On a grid of 64: what is drawn in which colour, in this order.
CALM = [("box", 8, 20, 32, 60), ("box", 8, 7, 29, 14)]
ANGRY = [("line", (32, 20), (36, 20), (56, 3), (56, 60), (32, 60))]
EYES = [("box", 14, 33, 25, 48), ("line", (39, 41), (50, 33), (50, 48), (39, 48))]
LEFT, TOP, RIGHT, BOTTOM = 8, 3, 56, 60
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


def mark(canvas: Image.Image, box: tuple[float, float, float], colours: tuple, whole: bool) -> None:
    """The logo without its tile, ``box`` = left, top and height in pixels. ``whole`` puts its edges on whole pixels."""
    left, top, height = box
    unit = height / (BOTTOM - TOP)
    big = Image.new("RGBA", (canvas.width * FINE, canvas.height * FINE))
    draw = ImageDraw.Draw(big)

    def at(x: float, y: float) -> tuple[float, float]:
        x, y = left + (x - LEFT) * unit, top + (y - TOP) * unit
        return (round(x) * FINE, round(y) * FINE) if whole else (x * FINE, y * FINE)

    for shapes, colour in zip((CALM, ANGRY, EYES), colours):
        for kind, *points in shapes:
            if kind == "box":
                (x0, y0), (x1, y1) = at(*points[:2]), at(*points[2:])
                draw.rectangle((x0, y0, x1 - 1, y1 - 1), fill = colour)
            else:
                draw.polygon([(x - (x == at(56, 0)[0]), y - (y == at(0, 60)[1])) for x, y in (at(*p) for p in points)], fill = colour)
    canvas.alpha_composite(big.resize(canvas.size, Image.Resampling.BOX))


def rounded(size: int) -> Image.Image:
    """The tile's shape as a mask."""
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
    fine = max(FINE, 2048 // size)
    mask = Image.new("L", (size * fine, size * fine))
    ImageDraw.Draw(mask).polygon([(x * size * fine / 1024, y * size * fine / 1024) for x, y in points], fill = 255)
    return mask.resize((size, size), Image.Resampling.BOX)


def tile(size: int, corners: bool = True, share: float | None = None) -> Image.Image:
    """The app's icon. Small ones hold a larger logo, set on whole pixels."""
    share = share or (0.86 if size <= 20 else 0.8 if size <= 32 else 0.74 if size <= 64 else 0.68)
    image = Image.new("RGBA", (size, size), NIGHT)
    height = size * share
    width = height * (RIGHT - LEFT) / (BOTTOM - TOP)
    whole = size <= 64
    if whole:
        height, width = round(height), round(width)
    left, top = (size - width) / 2, (size - height) / 2
    mark(image, (int(left), int(top), height) if whole else (left, top, height), (CREAM, RED, NIGHT), whole)
    if corners:
        image.putalpha(rounded(size))
    return image


def alone(size: int, colour: str, share: float = 0.92) -> Image.Image:
    """One colour with the eyes cut out, for menu bars."""
    shape = Image.new("RGBA", (size, size))
    height = round(size * share)
    left = round((size - height * (RIGHT - LEFT) / (BOTTOM - TOP)) / 2)
    mark(shape, (left, (size - height) // 2, height), ("#FFFFFF", "#FFFFFF", "#000000"), True)
    seen = Image.composite(shape.convert("L"), Image.new("L", shape.size), shape.getchannel("A"))
    image = Image.new("RGBA", shape.size, colour)
    image.putalpha(seen)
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
    # Cut out, for inside the snow globe. His red side shows there on every page.
    for title, act, at, box in (("fly", "done", 0.92, (17, 2, 79, 64)), ("warm", "oops", 2.3, (26, 14, 70, 58))):
        [drawing] = bat([(act, at, True, True)])
        whole = Image.new("RGBA", (96 * 6, 64 * 6))
        paint(whole, drawing, 0, 0, 6)
        save(whole.crop([edge * 6 for edge in box]), folder / f"{title}.webp", lossless = True)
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


def svg() -> None:
    def shapes(group: list, colour: str) -> str:
        path = ""
        for kind, *points in group:
            if kind == "box":
                x0, y0, x1, y1 = points
                path += f"M{x0} {y0}H{x1}V{y1}H{x0}Z"
            else:
                path += "M" + "L".join(f"{x} {y}" for x, y in points) + "Z"
        return f'<path fill="{colour}" d="{path}"/>'

    inside = shapes(CALM, CREAM) + shapes(ANGRY, RED) + shapes(EYES, NIGHT)
    half = 64 * 0.68 / (BOTTOM - TOP)
    place = f"translate({32 - 32 * half:.3f} {32 - 31.5 * half:.3f}) scale({half:.4f})"
    (ROOT / "brand/logo.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><path fill="{NIGHT}" transform="scale(.0625)" d="{TILE}"/>'
        f'<g transform="{place}">{inside}</g></svg>\n', encoding = "utf8", newline = "\n",
    )  # fmt: skip


def phone() -> None:
    note = (
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- SPDX-License-Identifier: AGPL-3.0-only -->\n'
        "<!-- Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0 -->\n<!-- Written by brand/make.py -->\n"
    )

    def data(group: list) -> str:
        return "".join(
            f"M{p[0]},{p[1]}H{p[2]}V{p[3]}H{p[0]}Z" if kind == "box" else "M" + "L".join(f"{x},{y}" for x, y in p) + "Z"
            for kind, *p in group
        )

    def path(group: list, colour: str, more: str = "") -> str:
        return f'<path android:fillColor="{colour}"{more} android:pathData="{data(group)}" />'

    def drawing(title: str, size: int, view: int, unit: float, inside: str, under: str = "") -> None:
        # The middle of the logo lies at 32, 31.5.
        x, y = view / 2 - 32 * unit, view / 2 - 31.5 * unit
        PHONE.joinpath(f"{title}.xml").write_text(
            f'{note}<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp" '
            f'android:viewportWidth="{view}" android:viewportHeight="{view}">\n{under}'
            f'    <group android:translateX="{x:.3f}" android:translateY="{y:.3f}" android:scaleX="{unit}" android:scaleY="{unit}">\n'
            f"        {inside}\n    </group>\n</vector>\n", encoding = "utf8", newline = "\n",
        )  # fmt: skip

    whole = "\n        ".join((path(CALM, CREAM), path(ANGRY, RED), path(EYES, NIGHT)))
    # One colour: the eyes are holes.
    plain = path(CALM + ANGRY + EYES, "#FFFFFF", ' android:fillType="evenOdd"')
    back = f'    <path android:fillColor="{NIGHT}" android:pathData="M0,0h108v108h-108z" />\n'
    PHONE.joinpath("icon_back.xml").write_text(
        f'{note}<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" '
        f'android:viewportWidth="108" android:viewportHeight="108">\n{back}</vector>\n', encoding = "utf8", newline = "\n",
    )  # fmt: skip
    # Launchers cut the icon to a circle 66 to 72 wide at the least.
    drawing("icon_front", 108, 108, 0.82, whole)
    drawing("icon_plain", 108, 108, 0.82, plain)
    drawing("sign", 24, 24, 0.38, plain)
    under = f'    <group android:translateX="51.2" android:translateY="51.2" android:scaleX="0.0875" android:scaleY="0.0875">\n        <path android:fillColor="{NIGHT}" android:pathData="{TILE}" />\n    </group>\n'
    drawing("face", 192, 192, 1.06, whole, under)


if __name__ == "__main__":
    bats()
    browser()
    window()
    svg()
    phone()
    print("drawn")
