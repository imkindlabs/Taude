# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Lists, reads and searches the folder somebody picked, without starting a program.

Commands wait for the sandbox, which Windows asks an administrator for. Without this a model could not even
look at the files it was asked about. It only opens regular files that resolve inside the folder."""

import os
import tempfile
import time

from core import project_files

READ_FILE_TOOL_NAME = "read_file"
READ_FILE_TOOL = {
    "type": "function",
    "function": {
        "name": READ_FILE_TOOL_NAME,
        "description": (
            "Read a file in the working directory, list a folder, or find text in the files. Prefer it over a "
            "command. With only a path it gives the text of that file, or the files in that folder ('.' is the "
            "working directory). With find it gives every line that contains that text, with file and line "
            "number. PDF, Word, Excel and PowerPoint files come as text. A long file comes in parts."
        ),
        "parameters": {
            "type": "object",
            "properties": {
                "path": {
                    "type": "string",
                    "description": "File or folder, relative to the working directory. Defaults to '.'.",
                },
                "find": {
                    "type": "string",
                    "description": "Text to look for, exactly as written but in any case. Leave out to read.",
                },
                "from_line": {
                    "type": "integer",
                    "description": "The line to start at, to go on with a long file. Defaults to 1.",
                },
            },
            "required": ["path"],
        },
    },
}

PART_LINES = 800
PART_CHARS = 40_000
LINE_CHARS = 2_000
MAX_BYTES = 20 * 1024 * 1024
LIST_ENTRIES = 300
FIND_LINES = 100
FIND_FILE_BYTES = 2 * 1024 * 1024
FIND_SECONDS = 5.0
_DOCUMENTS = frozenset(".pdf .docx .docm .doc .odt .rtf .xlsx .xlsm .xls .ods .pptx .ppt .odp .epub".split())
_PICTURES = frozenset(".png .jpg .jpeg .gif .webp .bmp".split())
_SECRET = "Error: '{path}' can hold passwords or keys, so it is not read. Ask the user for what you need from it."


def read_file(arguments: dict, workdir: str) -> str:
    path = arguments.get("path")
    path = "." if path is None or path == "" else path
    if not isinstance(path, str):
        return "Error: 'path' must be a string."
    root = os.path.realpath(workdir)
    if _secret(path):
        return _SECRET.format(path = path)
    try:
        path = _relative(path, root)
        here = os.path.realpath(os.path.join(root, *project_files.relative_parts(path)))
    except (project_files.ProjectPathError, OSError, ValueError):
        return f"Error: '{path}' is not inside the working directory. Use a relative path."
    find = arguments.get("find")
    if isinstance(find, str) and find.strip():
        return _find(root, path, here, find.strip())
    if os.path.isdir(here):
        return _list(root, path)
    return _read(root, path, arguments.get("from_line"))


def _relative(path: str, root: str) -> str:
    from .view_image import _strip_habit_prefix

    path = _strip_habit_prefix(path.strip(), root)
    if os.path.isabs(path):
        path = os.path.relpath(os.path.realpath(path), root)
    path = path.replace("\\", "/").strip("/")
    while path.startswith("./"):
        path = path[2:]
    return "" if path == "." else path


def _secret(path: str) -> bool:
    from .tools import _command_references_sensitive

    return _command_references_sensitive(path)


def _list(root: str, path: str) -> str:
    """The folder and what is in its folders, so one call shows how a project is laid out."""
    try:
        listing = project_files.list_directory(root, path, show_hidden = True)
    except project_files.ProjectPathError:
        return f"Error: the folder '{path}' cannot be opened."
    lines, cut = [], listing["truncated"]
    for entry in listing["entries"]:
        if entry["kind"] == "file":
            lines.append(f"{entry['name']} ({_size(entry['size'])})")
            continue
        lines.append(entry["name"] + "/")
        if entry["hidden"] or entry["name"] in project_files._SKIP_DIRS:
            continue
        try:
            inside = project_files.list_directory(root, f"{path}/{entry['name']}".strip("/"))
        except project_files.ProjectPathError:
            continue
        lines += [
            f"  {one['name']}/" if one["kind"] == "dir" else f"  {one['name']} ({_size(one['size'])})"
            for one in inside["entries"][:40]
        ]
        if len(inside["entries"]) > 40 or inside["truncated"]:
            lines.append("  ...")
    if not lines:
        return f"The folder {path or '.'} is empty."
    cut = cut or len(lines) > LIST_ENTRIES
    more = "\n(There is more. Give a folder to see only what is in it.)" if cut else ""
    return f"Files in {path or '.'}:\n" + "\n".join(lines[:LIST_ENTRIES]) + more


def _size(size: int) -> str:
    return f"{size} B" if size < 1024 else f"{size / 1024:.0f} KB" if size < 1024**2 else f"{size / 1024**2:.1f} MB"


def _read(root: str, path: str, from_line) -> str:
    extension = os.path.splitext(path)[1].lower()
    if extension in _PICTURES:
        return f"'{path}' is a picture. Open it with view_image if you have that tool."
    try:
        data = _bytes(root, path, MAX_BYTES)
    except project_files.ProjectPathError:
        return f"Error: there is no file '{path}'." + _similar(root, path)
    except ValueError:
        return f"Error: '{path}' is larger than {MAX_BYTES // 1024**2} MB."
    text = _document(data, extension) if extension in _DOCUMENTS else _text(data)
    if text is None:
        return f"'{path}' has no text that can be read ({_size(len(data))})."
    lines = text.splitlines()
    if not lines:
        return f"The file {path} is empty."
    try:
        start = max(1, int(from_line or 1))
    except (TypeError, ValueError):
        start = 1
    if start > len(lines):
        return f"Error: {path} has only {len(lines)} lines."
    part, used = [], 0
    for line in lines[start - 1 : start - 1 + PART_LINES]:
        line = line if len(line) <= LINE_CHARS else line[:LINE_CHARS] + " ...(line cut)"
        used += len(line) + 1
        if part and used > PART_CHARS:
            break
        part.append(line)
    end = start + len(part) - 1
    whole = start == 1 and end == len(lines)
    head = f"{path} ({len(lines)} lines)" if whole else f"{path}, lines {start} to {end} of {len(lines)}"
    more = f"\n(Go on with from_line={end + 1}.)" if end < len(lines) else ""
    return f"{head}:\n" + "\n".join(part) + more


def _bytes(root: str, path: str, most: int) -> bytes:
    handle, size = project_files.open_file(root, path)
    with os.fdopen(handle, "rb") as opened:
        if size > most:
            raise ValueError(path)
        return opened.read(most)


def _text(data: bytes) -> "str | None":
    if data[:2] in (b"\xff\xfe", b"\xfe\xff"):
        return data.decode("utf-16", errors = "replace")
    if b"\0" in data[:8192]:
        return None
    try:
        return data.decode("utf-8-sig")
    except UnicodeDecodeError:
        return data.decode("cp1252", errors = "replace")


def _document(data: bytes, extension: str) -> "str | None":
    """Read from a copy: the parsers take a path, and the one in the folder could change meanwhile."""
    from core.rag.parsers import parse

    handle, copy = tempfile.mkstemp(suffix = extension)
    try:
        with os.fdopen(handle, "wb") as written:
            written.write(data)
        text = "\n\n".join(page.text for page in parse(copy)).strip()
    except Exception:  # noqa: BLE001 - a damaged or locked document is an answer, not a crash
        return None
    finally:
        os.unlink(copy)
    return text or None


def _similar(root: str, path: str) -> str:
    found = project_files.search_files(root, os.path.basename(path), 5)["results"]
    return " Did you mean " + ", ".join(one["path"] for one in found) + "?" if found else ""


def _find(root: str, path: str, here: str, find: str) -> str:
    if os.path.isfile(here):
        names = iter([path])
    elif os.path.isdir(here):
        names = _files(root, path)
    else:
        return f"Error: there is no file or folder '{path}'." + _similar(root, path)
    wanted, found, until = find.casefold(), [], time.monotonic() + FIND_SECONDS
    cut = False
    for name in names:
        if time.monotonic() > until:
            cut = True
            break
        if name != path and _secret(name):
            continue
        try:
            text = _text(_bytes(root, name, FIND_FILE_BYTES))
        except (project_files.ProjectPathError, ValueError, OSError):
            continue
        if text is None or wanted not in text.casefold():
            continue
        for number, line in enumerate(text.splitlines(), 1):
            if wanted in line.casefold():
                found.append(f"{name}:{number}: {line.strip()[:300]}")
        if len(found) >= FIND_LINES:
            cut = True
            break
    if not found:
        return f"'{find}' is not in {path or 'any file'}." + (" Not every file was searched." if cut else "")
    return "\n".join(found[:FIND_LINES]) + ("\n(There is more. Look in one folder or for longer text.)" if cut else "")


def _files(root: str, path: str):
    """Every file below path, without the folders that programs fill."""
    pending = [path]
    while pending:
        folder = pending.pop(0)
        try:
            entries = project_files.list_directory(root, folder, show_hidden = True)["entries"]
        except project_files.ProjectPathError:
            continue
        for entry in entries:
            name = f"{folder}/{entry['name']}".strip("/")
            if entry["kind"] == "file":
                yield name
            elif not project_files._skips_dir(os.path.join(root, folder), entry["name"]):
                # A link to a folder above would go round for ever.
                if not os.path.islink(os.path.join(root, name)):
                    pending.append(name)
