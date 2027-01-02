# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Put this app's name into the server's messages while its package is built.

Upstream writes its product name into more than a thousand messages. Changing each in the source would make every
upstream merge a conflict, so the source keeps them and the built package gets the new name, as the interface does
(studio/frontend/vite-plugin-brand.ts). Identifiers, headers, commands, comments and true credits stay.

pyproject.toml runs this for every build. To see what it would change:

    python scripts/brand_server.py
"""

import io
import re
import sys
import tokenize
from pathlib import Path

try:
    from setuptools.command.build_py import build_py
except ImportError:  # outside a build, where only the dry run and the tests use this file
    build_py = object

ROOT = Path(__file__).resolve().parents[1]
OLD = "Unsloth"

# Upstream's own work, or the company. Under this app's name these would be false.
CREDITS = (
    "optimi[sz]ed|AI|Dynamic|GGUFs?|Docs|on GitHub|team|MTP|quants?|BNB|bnb|[Mm]odels|prebuilts?|pre-quant|converted|"
    r"Vulkan|llama\.cpp|sd\.cpp|release|Model Card|Speculative"
)
OWN_WORK = r"['’]s (?:own (?:quants|int8|uploads)|kernels|GPU kernels|NVFP4|FP8|fp8|build\b|ROCm)"
PRODUCT = re.compile(
    # The second case is a name right after the line break "\\n" in a string.
    rf"(?:(?<![\w$\-./@\\#])|(?<=[^\\]\\n)){OLD}(?: (?:Studio|Desktop)\b)?"
    rf"(?![\w$/*]|\\(?![n'\"])|-(?![a-z])|\.[\w+*]|:\/\/|\s*=(?!=)|{OWN_WORK}|\s+(?:{CREDITS})\b)"
)
# Names of files a person saves. The quote before them keeps headers out.
SAVED_FILE = re.compile(r"(?<=[\"'])unsloth(?=-(?:logs|token-usage|preview)-\{)")
# Read by the window, the installers or an existing database, which know them by these exact words.
KEEP = ("Unsloth UI Backend", "Unsloth Studio chat tools", "Unsloth BNB_ROCM_VERSION")
# A command that only upstream's own install has. The app does the same on a page, so its messages name that.
COMMAND = re.compile(r"(?:\b([Rr])un |(?<=pdate )(with) )?([`'])unsloth studio (?:update|setup)\3")
ENGINES = "Settings > About > Engines"
IN_APP = re.compile(r"(?:^|/)studio/backend/")
LEGAL = re.compile(r"Copyright|SPDX|All rights reserved")
# Training stays upstream's, and is turned off here. The importer reads chats from upstream's own app.
SKIP = re.compile(
    r"(?:^|/)(?:tests|vendor|core/training|core/data_recipe|core/export)/"
    r"|(?:models|routes)/(?:training|data_recipe|export)[^/]*\.py$|external_import/unsloth\.py$"
    r"|backend/(?:colab|utils/brand)\.py$|scripts/unsloth_freeze_report\.py$"
)


def brand_name(root: Path = ROOT) -> str:
    text = (root / "studio/frontend/src/config/brand.ts").read_text(encoding = "utf-8")
    return re.search(r'BRAND_NAME = "([^"]+)"', text)[1]


def rename_text(text: str, name: str, in_app: bool = False) -> str:
    """The new name in every sentence of ``text``. Works line by line, so nothing moves to another line."""

    def rename_line(line: str) -> str:
        if "nsloth" not in line or LEGAL.search(line):
            return line
        if in_app:
            line = COMMAND.sub(lambda match: {"R": "Open ", "r": "open "}.get(match[1], "in " if match[2] else "") + ENGINES, line)
        if "User-Agent" in line:
            line = re.sub(r"(?i)\bunsloth-?studio(?=[\"/-])", name.lower(), line)
        line = SAVED_FILE.sub(name.lower(), line)
        line = line.replace(f"{OLD}+Studio", name).replace("unsloth@localhost", f"{name.lower()}@localhost")
        for index, phrase in enumerate(KEEP):
            line = line.replace(phrase, f"\0{index}\0")
        line = PRODUCT.sub(name, line)
        article = "an" if name[0].upper() in "AEIOU" else "a"
        line = re.sub(rf"\b([Aa])n (?={name}\b)", lambda match: match[1] + article[1:] + " ", line)
        line = re.sub(rf"🦥 ?(?={name}\b)", "", line)
        return re.sub("\0(\\d+)\0", lambda match: KEEP[int(match[1])], line)

    return "\n".join(rename_line(line) for line in text.split("\n"))


def rename_python(source: str, name: str, in_app: bool = False) -> str:
    """Like ``rename_text``, leaving comments alone. The result has to compile."""
    if "nsloth" not in source:
        return source
    lines = source.split("\n")
    comments = {}
    for token in tokenize.generate_tokens(io.StringIO(source).readline):
        if token.type == tokenize.COMMENT:
            comments[token.start[0] - 1] = token.start[1]
    for index, line in enumerate(lines):
        end = comments.get(index, len(line))
        lines[index] = rename_text(line[:end], name, in_app) + line[end:]
    result = "\n".join(lines)
    if result != source:
        compile(result, "renamed", "exec", dont_inherit = True)
    return result


def rename_file(path: Path, name: str) -> bool:
    text = path.read_bytes().decode("utf-8")
    rename = rename_python if path.suffix == ".py" else rename_text
    result = rename(text, name, IN_APP.search(path.as_posix()) is not None)
    if result == text:
        return False
    path.write_bytes(result.encode("utf-8"))
    return True


def server_files(root: Path):
    """The server's messages and skills under ``root``: the source tree, or a package being built."""
    for folder, pattern in (
        ("studio", "*.py"),
        ("unsloth_cli", "*.py"),
        ("unsloth_cli", "*.md"),
        ("studio/backend/core/inference/bundled_skills", "*.md"),
    ):
        for path in sorted((root / folder).rglob(pattern)):
            relative = path.relative_to(root).as_posix()
            if "/node_modules/" not in relative and "/src-tauri/" not in relative and not SKIP.search(relative):
                yield path


def drop_leftovers(built: Path, source: Path = ROOT) -> int:
    """Take out of an earlier build what the source no longer has. The build only ever adds, and every build of the
    interface gives its files new names, so each package would carry all the older ones along."""
    gone = [path for path in built.rglob("*") if path.is_file() and not (source / path.relative_to(built)).exists()]
    for path in gone:
        path.unlink()
    return len(gone)


class BuildPy(build_py):
    """The usual copy into the package, then the new name. An editable install keeps upstream's wording."""

    def run(self):
        if getattr(self, "editable_mode", False):
            super().run()
            return
        drop_leftovers(Path(self.build_lib).resolve())
        # All of it again, not only what changed: a file left from an earlier build may carry an earlier name.
        self.force = True
        super().run()
        name = brand_name()
        changed = sum(rename_file(path, name) for path in server_files(Path(self.build_lib).resolve()))
        self.announce(f"{OLD} -> {name}: {changed} files", level = 2)


def main() -> int:
    name = brand_name()
    lines = files = 0
    for path in server_files(ROOT):
        before = path.read_text(encoding = "utf-8")
        after = rename_python(before, name) if path.suffix == ".py" else rename_text(before, name)
        changed = [new for old, new in zip(before.split("\n"), after.split("\n")) if old != new]
        files += bool(changed)
        lines += len(changed)
        for line in changed if "-v" in sys.argv[1:] else ():
            print(f"{path.relative_to(ROOT).as_posix()}: {line.strip()}")
    print(f"{OLD} -> {name}: {lines} lines in {files} files")
    return 0


if __name__ == "__main__":
    sys.exit(main())
