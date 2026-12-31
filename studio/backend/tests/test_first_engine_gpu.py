# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A new install names the computer's graphics card before any engine is downloaded."""

import pytest

import utils.hardware.hardware as hw
from core.inference.llama_cpp import LlamaCppBackend

RTX = {"index": 0, "name": "RTX 5060", "memory_total_gb": 8.0, "vram_used_gb": 1.0}


@pytest.fixture
def new_install(monkeypatch):
    monkeypatch.delenv("UNSLOTH_STUDIO_DISABLE_DEVICE_PROBE", raising = False)
    monkeypatch.setattr(hw, "get_device", lambda: hw.DeviceType.CPU)
    monkeypatch.setattr(LlamaCppBackend, "_find_llama_server_binary", staticmethod(lambda **_: None))
    monkeypatch.setattr(hw, "_nvidia_inference_devices", lambda **_: [])
    monkeypatch.setattr(hw, "get_physical_gpu_inventory", lambda **_: {"devices": []})
    return monkeypatch


def test_an_nvidia_card_is_named(new_install):
    new_install.setattr(hw, "_nvidia_inference_devices", lambda **_: [RTX])
    info = hw.get_first_engine_gpu_info()
    assert info["available"] is True and info["backend"] == "cuda"
    assert info["devices"] == [RTX]
    assert info["gguf_gpu_ids_supported"] is False


def test_an_amd_card_is_named_but_a_built_in_gpu_is_not(new_install):
    rows = [
        {"vendor": "intel", "index": 0, "name": "UHD Graphics", "memory_total_gb": 0.12},
        {"vendor": "amd", "index": 0, "name": "RX 7800 XT", "memory_total_gb": 16.0},
    ]
    new_install.setattr(hw, "get_physical_gpu_inventory", lambda **_: {"devices": rows})
    info = hw.get_first_engine_gpu_info()
    assert [d["name"] for d in info["devices"]] == ["RX 7800 XT"]
    assert info["backend"] == "vulkan"


def test_a_computer_without_a_card_says_nothing(new_install):
    assert hw.get_first_engine_gpu_info() is None


def test_an_installed_engine_answers_for_itself(new_install):
    new_install.setattr(hw, "_nvidia_inference_devices", lambda **_: [RTX])
    new_install.setattr(
        LlamaCppBackend, "_find_llama_server_binary", staticmethod(lambda **_: "llama-server")
    )
    assert hw.get_first_engine_gpu_info() is None


def test_a_failed_look_is_not_an_error(new_install):
    def broken(**_):
        raise OSError("driver is busy")

    new_install.setattr(hw, "_nvidia_inference_devices", broken)
    assert hw.get_first_engine_gpu_info() is None
