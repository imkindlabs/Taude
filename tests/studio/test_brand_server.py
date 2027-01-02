# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""The server's messages get this app's name when its package is built, and nothing else in them changes."""

import importlib.util
import os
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
        ('"Restart Unsloth to apply."', '"Restart Taude to apply."'),
        ('"Open Unsloth Studio, or Unsloth Desktop."', '"Open Taude, or Taude."'),
        ('"from the Unsloth UI"', '"from the Taude UI"'),
        ('"An Unsloth server"', '"A Taude server"'),
        (r'"\nUnsloth Studio is up"', r'"\nTaude is up"'),
        (r'"C:\\Unsloth"', r'"C:\\Unsloth"'),
        (r'"Unsloth\nis up"', r'"Taude\nis up"'),
        (r"'Unsloth Studio\'s log'", r"'Taude\'s log'"),
        (r'"Unsloth\\logs"', r'"Unsloth\\logs"'),
        ('"🦥 Unsloth Studio is running"', '"Taude is running"'),
        ('"X-Unsloth-Events"', '"X-Unsloth-Events"'),
        ('"Unsloth UI Backend"', '"Unsloth UI Backend"'),
        ('"Unsloth optimized llama.cpp"', '"Unsloth optimized llama.cpp"'),
        ('"Unsloth\'s GPU kernels"', '"Unsloth\'s GPU kernels"'),
        ('"unsloth/Qwen3-GGUF"', '"unsloth/Qwen3-GGUF"'),
        ('glob("Unsloth*Trainer.py")', 'glob("Unsloth*Trainer.py")'),
        ('{"User-Agent": "unsloth-studio"}', '{"User-Agent": "taude"}'),
        ('f"unsloth-logs-{stamp}.zip"', 'f"taude-logs-{stamp}.zip"'),
        ("f'attachment; filename=\"unsloth-preview-{editor}.zip\"'", "f'attachment; filename=\"taude-preview-{editor}.zip\"'"),
        ('get("x-unsloth-preview-instance")', 'get("x-unsloth-preview-instance")'),
        ('x = "Unsloth"  # Unsloth says so', 'x = "Taude"  # Unsloth says so'),
        ('"Run `unsloth studio update` to install it."', '"Open Settings > About > Engines to install it."'),
        ('"Try this, or run \'unsloth studio setup\'."', '"Try this, or open Settings > About > Engines."'),
        ('"Update with `unsloth studio update`."', '"Update in Settings > About > Engines."'),
        ("# Copyright 2026-present the Unsloth AI Inc. team.", "# Copyright 2026-present the Unsloth AI Inc. team."),
    ],
)
def test_only_the_product_name_changes(before, after):
    assert rename.rename_python(before, "Taude", in_app = True) == after


def test_a_command_stays_where_there_is_a_terminal():
    assert rename.rename_python('"Run `unsloth studio update`."', "Taude") == '"Run `unsloth studio update`."'


def test_every_renamed_file_still_compiles_and_keeps_its_code():
    word = re.compile(r"(?:(?i:unsloth-?studio|unsloth(?=@localhost|-logs-\{|-token-usage-\{|-preview-\{)|taude)|Unsloth(?: (?:Studio|Desktop)\b|\+Studio)?|🦥 ?|(?:\b[Rr]un |(?<=pdate )with )?[`']unsloth studio (?:update|setup)[`']|(?:\b[Oo]pen |(?<=pdate )in )?Settings > About > Engines)+")
    changed = 0
    for path in rename.server_files(ROOT):
        source = path.read_text(encoding = "utf-8")
        # rename_python compiles whatever it changes.
        result = (rename.rename_python if path.suffix == ".py" else rename.rename_text)(
            source, "Taude", rename.IN_APP.search(path.as_posix()) is not None
        )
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
    assert rename.drop_leftovers(built, source) == 1
    assert [path.name for path in (built / "studio/dist").iterdir()] == ["same.js"]
    assert len(list((source / "studio/dist").iterdir())) == 2
    assert rename.drop_leftovers(tmp_path / "never built", source) == 0


def test_a_file_from_an_earlier_build_does_not_keep_its_earlier_name(tmp_path, monkeypatch):
    pytest.importorskip("setuptools")
    from setuptools import Distribution

    source, built = tmp_path / "source", tmp_path / "built"
    for root, says in ((source, "Unsloth Studio is shutting down."), (built, "Formername is shutting down.")):
        (root / "studio").mkdir(parents = True)
        (root / "studio/__init__.py").write_text(f'SAYS = "{says}"\n')
    # The source is older than what was built from it, as it is for every file nobody touched since.
    os.utime(source / "studio/__init__.py", (1, 1))
    monkeypatch.chdir(source)
    monkeypatch.setattr(rename, "drop_leftovers", lambda built: 0)
    build = rename.BuildPy(Distribution({"packages": ["studio"], "script_name": "setup.py"}))
    build.build_lib = str(built)
    build.ensure_finalized()
    build.run()
    assert (built / "studio/__init__.py").read_text() == f'SAYS = "{rename.brand_name()} is shutting down."\n'


def test_the_server_and_the_interface_share_one_name():
    assert brand.BRAND_NAME == rename.brand_name()
    config = (ROOT / "studio/src-tauri/tauri.conf.json").read_text(encoding = "utf-8")
    assert f'"identifier": "{brand.APP_ID}"' in config


@pytest.mark.skipif(sys.version_info < (3, 10), reason = "the server needs a newer Python")
def test_a_folder_made_under_the_former_name_stays_in_use(tmp_path):
    assert brand.app_folder(tmp_path) == tmp_path / brand.BRAND_NAME
    (tmp_path / brand.FORMER_NAME).mkdir()
    assert brand.app_folder(tmp_path) == tmp_path / brand.FORMER_NAME
    (tmp_path / brand.BRAND_NAME).mkdir()
    assert brand.app_folder(tmp_path) == tmp_path / brand.BRAND_NAME


def test_computer_use_never_controls_this_apps_own_window(monkeypatch):
    monkeypatch.syspath_prepend(str(ROOT / "studio/backend"))
    from core.inference.computer_use.backends import FrontWindow
    from core.inference.computer_use.policy import is_own_window

    for name in (brand.BRAND_NAME, brand.UPSTREAM_NAME):
        assert is_own_window(FrontWindow(app = name, title = name))
        assert is_own_window(FrontWindow(app = "Firefox", title = f"Chat - {name}"))
        assert is_own_window(FrontWindow(app = "x", app_id = f"{name}.exe", title = "x"))
    assert is_own_window(FrontWindow(app = "x", app_id = brand.APP_ID, title = "x"))
    assert not is_own_window(FrontWindow(app = "Taudeer", app_id = "taudeer.exe", title = "Taudeer notes"))
