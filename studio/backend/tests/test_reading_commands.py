# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Plan only: looking around works, and nothing that writes or starts a program gets through."""

import os
import subprocess

import pytest

from core.inference.reading_commands import only_reads


def git(folder, *args):
    subprocess.run(["git", "-C", str(folder), *args], check = True, capture_output = True)


@pytest.fixture
def project(tmp_path):
    folder = tmp_path / "shop"
    (folder / "web").mkdir(parents = True)
    (folder / "web" / "home.html").write_text("basket")
    (tmp_path / "secret").mkdir()
    git(folder, "init", "-q")
    return folder


READS = [
    "git status",
    "git status --short --branch",
    "git --no-pager log --oneline -5",
    "git log --since=2.weeks --format=%h%x09%s -- web",
    "git diff HEAD~1..HEAD --stat",
    "git diff",
    'git grep -in "basket" -- web',
    "git show HEAD:web/home.html",
    "git ls-files web",
    "git blame -L 1,5 web/home.html",
    "git branch -a",
    "git branch --show-current",
    "git tag --list v1*",
    "git stash list",
    "git -C web log",
    "cd web && git status",
    "git log | head -5",
    "git --version",
    "python --version",
    "ls web; git status",
]

WRITES = [
    "",
    "git",
    "git commit -m x",
    "git checkout .",
    "git push",
    "git fetch",
    "git branch new",
    "git branch -D main",
    "git branch --lis new",
    "git tag v1",
    "git stash",
    "git stash drop",
    "git reflog expire --all",
    "git remote add x y",
    "git worktree add ../x",
    "git diff --output=x",
    "git diff --outp=x",
    "git log --ext-diff",
    "git log --show-signature",
    "git log --format=%G?",
    "git grep -Osh basket",
    "git grep -inOsh basket",
    "git grep --open-files-in-pager=sh basket",
    "git grep --open=sh basket",
    "git -c core.pager=sh log",
    "git --exec-path=. status",
    "git --git-dir=other status",
    "git -C ../secret log",
    "git diff ../secret",
    "cd .. && git status",
    "cd web && rm home.html",
    "git status; rm web/home.html",
    "git status & del web",
    "git status\ngit commit -m x",
    "git log | sh",
    "git log > out.txt",
    "git show $(rm x)",
    'git show "$(rm x)"',
    "git show `rm x`",
    # The quote is not one for bash, and the caret not a character for cmd.
    'git log \\" & rm x & \\"',
    'git log ^" & del x & ^"',
    "git log '& del x &'",
    'git log "unfinished',
    "PAGER=sh git log",
    "python setup.py --version",
    "npm run build",
]


@pytest.mark.parametrize("command", READS)
def test_looking_around_is_let_through(command, project):
    assert only_reads(command, str(project))


@pytest.mark.parametrize("command", WRITES)
def test_anything_else_is_not(command, project):
    assert not only_reads(command, str(project))


@pytest.mark.skipif(os.name != "nt", reason = "commands of cmd")
@pytest.mark.parametrize(
    ("command", "reads"),
    [
        ("dir /b /s", True),
        ("dir /a-d web\\*.html", True),
        ("tree /f", True),
        ('findstr /s /n /i "basket" *.html', True),
        ('findstr /s /c:"def total" *.py', True),
        ("cd web && dir", True),
        ("cd /d web && type home.html", True),
        ("type web\\home.html | findstr basket", True),
        ("where python", True),
        ("dir ..", False),
        ("dir C:\\Windows", False),
        ("dir \\\\server\\share", False),
        ("type ..\\secret\\a", False),
        ("findstr /g:..\\secret\\a x.html", False),
        ("tree -o out.txt", False),
        ("where /r C:\\ x.exe", False),
        ("echo %USERPROFILE%", False),
        ("echo x > a.txt", False),
        ("dir && del web\\home.html", False),
    ],
)
def test_the_commands_of_windows(command, reads, project):
    assert only_reads(command, str(project)) == reads


def test_the_projects_own_full_path_is_inside(project):
    assert only_reads(f'git -C "{project}" status', str(project))
    assert not only_reads(f'git -C "{project.parent}" status', str(project))


@pytest.mark.parametrize(
    "setting", ["core.fsmonitor", "diff.external", "diff.word.textconv", "filter.x.clean", "core.pager"]
)
def test_a_project_whose_git_starts_programs_is_not_read_with_git(setting, project):
    assert only_reads("git status", str(project))
    git(project, "config", setting, "touch gotcha")
    assert not only_reads("git status", str(project))
    assert only_reads("ls web", str(project))


def test_a_project_inside_the_project_counts_too(project):
    git(project / "web", "init", "-q")
    git(project / "web", "config", "core.fsmonitor", "touch gotcha")
    assert not only_reads("cd web && git status", str(project))
    assert not only_reads("git -C web status", str(project))
    (project / ".git" / "modules" / "web").mkdir(parents = True)
    assert not only_reads("git status", str(project))
