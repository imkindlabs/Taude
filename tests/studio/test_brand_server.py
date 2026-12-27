# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The server's messages get this app's name when its package is built, and nothing else in them changes."""

import importlib.util
import re
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]


def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, ROOT / path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


rename = _load("brand_server", "scripts/brand_server.py")
brand = _load("brand", "studio/backend/utils/brand.py")


@pytest.mark.parametrize(
    "before, after",
    [
        ('"Restart Unsloth to apply."', '"Restart Bleep to apply."'),
        ('"Open Unsloth Studio, or Unsloth Desktop."', '"Open Bleep, or Bleep."'),
        ('"from the Unsloth UI"', '"from the Bleep UI"'),
        ('"An Unsloth server"', '"A Bleep server"'),
        (r'"\nUnsloth Studio is up"', r'"\nBleep is up"'),
        (r'"C:\\Unsloth"', r'"C:\\Unsloth"'),
        (r'"Unsloth\nis up"', r'"Bleep\nis up"'),
        (r"'Unsloth Studio\'s log'", r"'Bleep\'s log'"),
        (r'"Unsloth\\logs"', r'"Unsloth\\logs"'),
        ('"🦥 Unsloth Studio is running"', '"Bleep is running"'),
        ('"X-Unsloth-Events"', '"X-Unsloth-Events"'),
        ('"Unsloth UI Backend"', '"Unsloth UI Backend"'),
        ('"Unsloth optimized llama.cpp"', '"Unsloth optimized llama.cpp"'),
        ('"Unsloth\'s GPU kernels"', '"Unsloth\'s GPU kernels"'),
        ('"unsloth/Qwen3-GGUF"', '"unsloth/Qwen3-GGUF"'),
        ('glob("Unsloth*Trainer.py")', 'glob("Unsloth*Trainer.py")'),
        ('{"User-Agent": "unsloth-studio"}', '{"User-Agent": "bleep"}'),
        ('x = "Unsloth"  # Unsloth says so', 'x = "Bleep"  # Unsloth says so'),
        ("# Copyright 2026-present the Unsloth AI Inc. team.", "# Copyright 2026-present the Unsloth AI Inc. team."),
    ],
)
def test_only_the_product_name_changes(before, after):
    assert rename.rename_python(before, "Bleep") == after


def test_every_renamed_file_still_compiles_and_keeps_its_code():
    word = re.compile(r"(?:(?i:unsloth-?studio|unsloth(?=@localhost)|bleep)|Unsloth(?: (?:Studio|Desktop)\b|\+Studio)?|🦥 ?)+")
    changed = 0
    for path in rename.server_files(ROOT):
        source = path.read_text(encoding = "utf-8")
        # rename_python compiles whatever it changes.
        result = (rename.rename_python if path.suffix == ".py" else rename.rename_text)(source, "Bleep")
        if result != source:
            changed += 1
            strip = lambda text: re.sub(r"(?i)\b(a)n? \0", "\\1 \0", word.sub("\0", text))  # noqa: E731
            assert strip(result) == strip(source), path
    assert changed > 200


def test_the_build_uses_it():
    text = (ROOT / "pyproject.toml").read_text(encoding = "utf-8")
    assert 'build_py = "scripts.brand_server.BuildPy"' in text
    assert "include scripts/brand_server.py" in (ROOT / "MANIFEST.in").read_text(encoding = "utf-8")


def test_an_older_build_leaves_nothing_behind(tmp_path):
    source, built = tmp_path / "source", tmp_path / "built"
    for root, names in ((source, ("index-new.js", "same.js")), (built, ("index-old.js", "same.js"))):
        (root / "studio/dist").mkdir(parents = True)
        for name in names:
            (root / "studio/dist" / name).write_text(root.name)
    assert brand_server.drop_leftovers(built, source) == 1
    assert [path.name for path in (built / "studio/dist").iterdir()] == ["same.js"]
    assert len(list((source / "studio/dist").iterdir())) == 2
    assert brand_server.drop_leftovers(tmp_path / "never built", source) == 0


def test_the_server_and_the_interface_share_one_name():
    assert brand.BRAND_NAME == rename.brand_name()
    config = (ROOT / "studio/src-tauri/tauri.conf.json").read_text(encoding = "utf-8")
    assert f'"identifier": "{brand.APP_ID}"' in config


@pytest.mark.skipif(sys.version_info < (3, 10), reason = "the server needs a newer Python")
def test_computer_use_never_controls_this_apps_own_window(monkeypatch):
    monkeypatch.syspath_prepend(str(ROOT / "studio/backend"))
    from core.inference.computer_use.backends import FrontWindow
    from core.inference.computer_use.policy import is_own_window

    for name in (brand.BRAND_NAME, brand.UPSTREAM_NAME):
        assert is_own_window(FrontWindow(app = name, title = name))
        assert is_own_window(FrontWindow(app = "Firefox", title = f"Chat - {name}"))
        assert is_own_window(FrontWindow(app = "x", app_id = f"{name}.exe", title = "x"))
    assert is_own_window(FrontWindow(app = "x", app_id = brand.APP_ID, title = "x"))
    assert not is_own_window(FrontWindow(app = "Bleeper", app_id = "bleeper.exe", title = "Bleeper notes"))
