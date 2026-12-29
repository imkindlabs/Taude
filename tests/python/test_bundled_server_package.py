# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""The window brings Bleep's server along. Nothing may fetch it from the package index, which has Unsloth's own
server under the same name."""

from __future__ import annotations

import re
import sys
from pathlib import Path, PureWindowsPath

import pytest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "studio"))

import install_python_stack as ips  # noqa: E402

OWN = "C:/Program Files/Bleep/server/unsloth-1.2.3-py3-none-any.whl"


@pytest.fixture
def own(monkeypatch):
    monkeypatch.setenv("BLEEP_SERVER_PACKAGE", OWN)
    monkeypatch.setenv("UNSLOTH_DESKTOP_BACKEND_VERSION", "1.2.3")


@pytest.mark.parametrize("no_torch", [True, False])
def test_an_update_installs_the_file_from_the_window(own, monkeypatch, no_torch):
    monkeypatch.setattr(ips, "NO_TORCH", no_torch)
    assert ips._desktop_unsloth_spec("unsloth") == (OWN, "unsloth-zoo")


def test_only_the_server_is_replaced_by_it(own):
    assert ips._core_spec("Unsloth") == OWN
    assert ips._core_spec("unsloth-zoo") == "unsloth-zoo"


def test_without_one_the_name_stays(monkeypatch):
    monkeypatch.delenv("BLEEP_SERVER_PACKAGE", raising=False)
    assert ips._core_spec("unsloth") == "unsloth"


def test_a_damaged_server_is_repaired_from_it(own, monkeypatch):
    damaged = {"unsloth"}
    asked = []

    def install(_label, *args, **_kwargs):
        asked.append(args)
        damaged.clear()
        return True

    monkeypatch.setattr(ips, "pip_install_try", install)
    monkeypatch.setattr(ips.install_manifest, "installed_versions", lambda _name: ["1.2.3"])
    monkeypatch.setattr(
        ips.install_manifest,
        "damaged_payload_files",
        lambda name, **_kwargs: ["gone.py"] if name in damaged else [],
    )
    assert ips._repair_damaged_core_payload(("unsloth", "unsloth-zoo"))
    ((*_, last),) = asked
    assert last == OWN


@pytest.mark.parametrize("script", ["install.ps1", "install.sh", "studio/setup.ps1", "studio/setup.sh"])
def test_every_installer_knows_it(script):
    assert "BLEEP_SERVER_PACKAGE" in (ROOT / script).read_text(encoding="utf-8")


def test_the_window_and_the_server_say_the_same_version():
    window = (ROOT / "studio/src-tauri/Cargo.toml").read_text(encoding="utf-8")
    server = (ROOT / "studio/backend/utils/bleep_version.py").read_text(encoding="utf-8")
    (ours,) = re.findall(r'^BLEEP_VERSION = "(.+)"$', server, re.M)
    assert re.search(r'^version = "(.+)"$', window, re.M).group(1) == ours


@pytest.mark.parametrize(
    "text, encoding, named",
    [
        (r"C:\Users\Sam\.cargo\registry\ring.rs", "utf-8", True),
        (r"c:\users\sam\CARGO~1", "utf-16-le", True),
        ("C:/Users/Sam/x", "utf-8", True),
        (r"C:\\Users\\Sam\\x", "utf-8", True),
        (r"D:\source\target\libraries\ring.rs", "utf-8", False),
    ],
)
def test_a_setup_file_must_not_name_who_built_it(monkeypatch, text, encoding, named):
    monkeypatch.syspath_prepend(str(ROOT / "studio/src-tauri"))
    import make_setup

    data = b"\x00\x01" + text.encode(encoding) + b"\xff"
    assert make_setup.names_the_user_folder(data, PureWindowsPath(r"C:\Users\Sam")) is named
