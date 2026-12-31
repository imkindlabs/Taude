# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Which Terminal commands only read, for Plan only.

The everyday check is made for asking, so it calls every git command and most Windows ones unsafe. Refused
instead of asked, that left a model unable to look around at all. This one knows them. Everything here is a
list of what is known to read: a command, an option or a character that is not on it is not let through."""

import os
import re
import subprocess

_GIT_READS = frozenset(
    "status log show diff grep ls-files ls-tree blame shortlog describe rev-parse rev-list merge-base cat-file".split()
)
# Subcommands that also write: only these exact words may follow them.
_GIT_LISTS = {
    "branch": frozenset("-a -r -v -vv --all --remotes --list --verbose --show-current".split()),
    "tag": frozenset("-l --list".split()),
    "remote": frozenset(),
    "stash": frozenset(("list",)),
    "worktree": frozenset(("list",)),
    "reflog": frozenset(("show",)),
}
# git takes any unambiguous beginning of an option (--outp=x writes a file), so these are matched whole.
_GIT_OPTIONS = frozenset(
    (
        "abbrev abbrev-commit abbrev-ref after after-context all always author before before-context branch "
        "break cached check color context count date decorate deleted diff-filter exclude-standard "
        "extended-regexp files-with-matches first-parent fixed-strings follow format graph grep heading "
        "ignore-all-space ignore-blank-lines ignore-case ignore-space-change ignored is-inside-work-tree "
        "line-number list long max-count max-depth merges modified name-only name-status no-color no-decorate "
        "no-ext-diff no-merges no-patch no-textconv numstat oneline others patch perl-regexp porcelain pretty "
        "reverse short shortstat show-current show-toplevel since staged stat summary tags unified untracked "
        "untracked-files until verify word-diff word-regexp"
    ).split()
)
# Settings of a project that name a program, which git would then start while it reads.
_GIT_STARTS_A_PROGRAM = re.compile(
    r"^(core\.(fsmonitor|pager|sshcommand|hookspath)|pager\..*|diff\.external|diff\..*\.(command|textconv)"
    r"|filter\..*|gpg\..*|log\.showsignature|alias\..*)$",
    re.IGNORECASE,
)
_WINDOWS_READS = frozenset(("dir", "tree", "findstr", "type", "where", "echo"))
_WINDOWS_SWITCH = re.compile(r"^/[A-Za-z?]{1,3}(-[A-Za-z]{1,3})?(:.*)?$")
_ASKS_VERSION = frozenset(
    "python py python3 node npm pnpm yarn bun git pip uv cargo rustc go java dotnet deno ruby php".split()
)


def only_reads(command: str, workdir: "str | None") -> bool:
    """Whether every part of ``command`` is known to read, in and below ``workdir``."""
    from core.inference.tools import _command_references_sensitive, is_potentially_unsafe_tool_call

    parts = _parts(command)
    if not parts or not workdir or _command_references_sensitive(command):
        return False
    folder = root = os.path.realpath(workdir)
    for part in parts:
        words = _words(part)
        if not words:
            return False
        name, rest = words[0].lower().removesuffix(".exe"), words[1:]
        if name in ("cd", "chdir"):
            rest = rest[1:] if rest[:1] in (["/d"], ["/D"]) else rest
            folder = _inside(rest[0], folder, root) if len(rest) == 1 else None
            if folder is None:
                return False
        elif name == "git":
            if rest not in (["--version"], ["version"]) and not _git_reads(rest, folder, root):
                return False
        elif name in _ASKS_VERSION and rest in (["--version"], ["-V"], ["-v"]):
            continue
        elif os.name == "nt" and name in _WINDOWS_READS:
            if not _windows_reads(name, rest, folder, root):
                return False
        elif is_potentially_unsafe_tool_call("terminal", {"command": part}):
            return False
    return True


def _parts(command: str) -> "list[str] | None":
    """The commands in one line. Only double quotes hide a separator, because cmd knows no others. None for
    anything that cmd and bash read differently, that writes, or that starts a command inside another."""
    if re.search(r'[`\r\n]|\$[({A-Za-z_]|\\"', command):
        return None
    if any(name in os.environ for name in re.findall(r"%([^%]+)%", command)):
        return None
    parts, part, quoted = [], "", False
    for char in command:
        if char == '"':
            quoted = not quoted
        elif not quoted and char in "<>^()":
            return None
        elif not quoted and char in "&|;":
            if part.strip():
                parts.append(part)
            part = ""
            continue
        part += char
    return None if quoted else [*parts, part] if part.strip() else parts


def _words(part: str) -> "list[str]":
    return [word.replace('"', "").strip("'") for word in re.findall(r'(?:"[^"]*"|\S)+', part)]


def _inside(path: str, folder: str, root: str) -> "str | None":
    """The full path, or None for one that leaves the project."""
    if path.startswith("~") or path.startswith("\\\\"):
        return None
    try:
        full = os.path.realpath(os.path.join(folder, path))
        return full if os.path.commonpath((full, root)) == root else None
    except ValueError:  # another drive
        return None


def _windows_reads(name: str, rest: "list[str]", folder: str, root: str) -> bool:
    if name == "echo":
        return True
    pattern_given = any(word.lower().startswith(("/c:", "/g:")) for word in rest)
    for word in rest:
        if _WINDOWS_SWITCH.match(word):
            # /f: and /g: name a file, /d: folders. /c: is what to look for.
            letter, _, value = word[1:].partition(":")
            if value and letter.lower() != "c" and _inside(value, folder, root) is None:
                return False
        elif word.startswith("-"):
            return False
        elif name == "findstr" and not pattern_given:
            pattern_given = True
        elif name != "where" and _inside(word, folder, root) is None:
            return False
        elif name == "where" and re.search(r"[\\/:]", word):
            return False
    return True


def _git_reads(rest: "list[str]", folder: str, root: str) -> bool:
    while rest[:1] in (["--no-pager"], ["-P"], ["-C"]):
        if rest[0] == "-C":
            folder = _inside(rest[1], folder, root) if len(rest) > 1 else None
            if folder is None:
                return False
            rest = rest[1:]
        rest = rest[1:]
    if not rest:
        return False
    name, options = rest[0], rest[1:]
    if name in _GIT_LISTS:
        # A name after "branch" or "tag" makes one, except where a list was asked for.
        listing = any(word in ("-l", "--list") for word in options)
        if any(word not in _GIT_LISTS[name] and (word[:1] == "-" or not listing) for word in options):
            return False
        if name in ("stash", "worktree") and options != ["list"]:
            return False
    elif name in _GIT_READS:
        for word in options:
            if word == "--":
                break
            if word.startswith("--"):
                option, _, value = word[2:].partition("=")
                # %G in a format checks a signature, with the program the settings name.
                if option not in _GIT_OPTIONS or "%G" in value:
                    return False
            elif name == "grep" and re.match(r"-[^-]*O", word):
                return False
        for word in options:
            if (word.startswith(("/", "~", "\\")) or ".." in re.split(r"[\\/]", word) or word[1:2] == ":") and (
                _inside(word, folder, root) is None
            ):
                return False
    else:
        return False
    return not _git_starts_programs(folder)


def _git_starts_programs(folder: str) -> bool:
    """A project can come with git settings that name programs. Reading them starts none."""
    try:
        done = subprocess.run(
            ["git", "-C", folder, "config", "--show-scope", "--name-only", "--list"],
            capture_output = True,
            text = True,
            encoding = "utf-8",
            errors = "replace",
            timeout = 10,
            creationflags = getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        common = subprocess.run(
            ["git", "-C", folder, "rev-parse", "--git-common-dir"],
            capture_output = True,
            text = True,
            encoding = "utf-8",
            errors = "replace",
            timeout = 10,
            creationflags = getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
    except (OSError, subprocess.SubprocessError):
        return True
    if done.returncode != 0:
        return True
    for line in done.stdout.splitlines():
        scope, _, name = line.partition("\t")
        if scope in ("local", "worktree") and _GIT_STARTS_A_PROGRAM.match(name.strip()):
            return True
    # A project inside this one has settings of its own, and git status looks into it.
    where = common.stdout.strip()
    return bool(where) and os.path.isdir(os.path.join(folder, where, "modules"))
