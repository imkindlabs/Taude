# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Transform, Inpaint, Extend and Upscale on the native engine: what sd.cpp is asked for."""

import base64
import io

import pytest
from PIL import Image, ImageDraw

from core.inference import sd_cpp_redraw
from core.inference.sd_cpp_args import build_img_gen_request

from .test_sd_cpp_backend import _FakeEngine, _loaded_backend


def _b64(image) -> str:
    buf = io.BytesIO()
    image.save(buf, format = "PNG")
    return "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode("ascii")


def _photo(width = 512, height = 384, color = (200, 40, 40)):
    return _b64(Image.new("RGB", (width, height), color))


def _mask(width = 512, height = 384, box = (100, 100, 200, 200)):
    mask = Image.new("L", (width, height), 0)
    ImageDraw.Draw(mask).rectangle(box, fill = 255)
    return _b64(mask)


def _klein(monkeypatch, refs = None):
    refs = [] if refs is None else refs
    engine = _FakeEngine()
    backend = _loaded_backend("flux.2-klein", engine = engine)
    calls = []

    def _capture(files, params, output_path, **kw):
        # The paths live in the run's temporary folder: read them while it exists.
        opened = {
            key: Image.open(getattr(params, key)).convert("RGB").copy()
            for key in ("init_img", "mask")
            if getattr(params, key)
        }
        calls.append((params, opened, [Image.open(p).size for p in params.ref_images]))
        refs.extend(Image.open(p).convert("RGB").copy() for p in params.ref_images)
        Image.new("RGB", (params.width, params.height), (0, 0, 255)).save(output_path)

    monkeypatch.setattr(engine, "generate", _capture)
    return backend, calls


def test_every_mode_of_the_images_page_is_offered(monkeypatch):
    backend, _ = _klein(monkeypatch)
    assert backend.status()["workflows"] == [
        "txt2img",
        "reference",
        "edit",
        "img2img",
        "inpaint",
        "outpaint",
        "upscale",
    ]
    # Families nobody has tried a source image with keep saying no.
    assert _loaded_backend("flux.1").status()["workflows"] == ["txt2img"]


def test_transform_starts_from_the_source_at_its_own_shape(monkeypatch):
    backend, calls = _klein(monkeypatch)
    out = backend.generate(
        prompt = "p", steps = 4, seed = 1, init_image = _photo(), strength = 0.6, width = 1024, height = 1024
    )
    params, opened, refs = calls[0]
    assert (params.width, params.height) == (512, 384) == opened["init_img"].size
    assert params.strength == 0.6 and params.mask is None and refs == []
    assert out["workflow"] == "img2img"


def test_inpaint_keeps_every_pixel_outside_the_mask(monkeypatch):
    backend, calls = _klein(monkeypatch)
    out = backend.generate(
        prompt = "p",
        steps = 4,
        seed = 1,
        init_image = _photo(),
        mask_image = _mask(),
        strength = 1.0,
        width = 1024,
        height = 1024,
    )
    params, opened, refs = calls[0]
    assert set(opened) == {"init_img", "mask"} and params.strength == 1.0
    # The model also sees the whole source, or what it paints stops at the mask's edge.
    assert refs == [(512, 384)]
    assert out["workflow"] == "inpaint"
    image = out["images"][0]
    assert image.getpixel((150, 150)) == (0, 0, 255)
    assert image.getpixel((20, 20)) == (200, 40, 40)
    assert image.getpixel((400, 300)) == (200, 40, 40)


@pytest.mark.parametrize(
    ("box", "words"),
    [
        ((100, 100, 200, 200), "Replace the white spot with a natural part of the picture: a cat"),
        # Everything right of a column: a picture on a wider canvas.
        ((384, 0, 511, 383), "Outpaint as a seamless 2D perspective extension of the scene. a cat"),
    ],
)
def test_an_editing_model_gets_a_blank_and_is_told_what_to_do_with_it(monkeypatch, box, words):
    refs = []
    backend, calls = _klein(monkeypatch, refs)
    out = backend.generate(
        prompt = "a cat", steps = 4, seed = 1, init_image = _photo(), mask_image = _mask(box = box)
    )
    assert calls[0][0].prompt.endswith(words)
    assert refs[0].getpixel((box[0] + 20, box[1] + 20)) == (255, 255, 255)
    assert refs[0].getpixel((20, 20)) == (200, 40, 40)
    # The source itself is not touched.
    assert calls[0][1]["init_img"].getpixel((box[0] + 20, box[1] + 20)) == (200, 40, 40)
    assert out["workflow"] == "inpaint"


def test_below_full_strength_the_model_sees_what_was_there(monkeypatch):
    refs = []
    backend, calls = _klein(monkeypatch, refs)
    backend.generate(
        prompt = "a cat", steps = 4, seed = 1, init_image = _photo(), mask_image = _mask(), strength = 0.5
    )
    assert calls[0][0].prompt == "a cat"
    assert refs[0].getpixel((150, 150)) == (200, 40, 40)


def test_the_new_part_takes_the_light_of_the_part_beside_it():
    source = Image.new("RGB", (256, 128), (120, 130, 140))
    mask = Image.new("L", source.size, 0)
    ImageDraw.Draw(mask).rectangle((128, 0, 255, 127), fill = 255)
    # The model made everything 20 darker, and drew something in the new half.
    made = Image.new("RGB", source.size, (100, 110, 120))
    ImageDraw.Draw(made).rectangle((220, 40, 250, 90), fill = (10, 10, 10))
    image = sd_cpp_redraw.Redraw("inpaint", source, 1.0, mask = mask).finish(made)
    for x in (10, 120, 135, 180, 210):
        assert max(abs(a - b) for a, b in zip(image.getpixel((x, 20)), (120, 130, 140))) <= 2, x
    assert all(abs(value - 30) <= 1 for value in image.getpixel((235, 60)))
    # Something else entirely is content, not light.
    far = sd_cpp_redraw.Redraw("inpaint", source, 1.0, mask = mask).finish(Image.new("RGB", source.size))
    assert far.getpixel((200, 60)) == (0, 0, 0)


def test_upscale_enlarges_first_and_adds_detail(monkeypatch):
    backend, calls = _klein(monkeypatch)
    out = backend.generate(prompt = "p", steps = 4, seed = 1, init_image = _photo(), upscale = 2)
    params, opened, refs = calls[0]
    assert opened["init_img"].size == (1024, 768) == out["images"][0].size
    assert params.strength == sd_cpp_redraw.UPSCALE_STRENGTH and refs == [(512, 384)]
    assert out["workflow"] == "upscale"


def test_upscale_refuses_what_it_cannot_enlarge(monkeypatch):
    backend, calls = _klein(monkeypatch)
    with pytest.raises(ValueError, match = "would not enlarge"):
        backend.generate(prompt = "p", steps = 4, seed = 1, init_image = _photo(2048, 1024), upscale = 2)
    assert calls == []


def test_an_empty_mask_is_named(monkeypatch):
    backend, calls = _klein(monkeypatch)
    empty = _b64(Image.new("L", (512, 384), 0))
    with pytest.raises(ValueError, match = "mask is empty"):
        backend.generate(prompt = "p", steps = 4, seed = 1, init_image = _photo(), mask_image = empty)
    assert calls == []


def test_a_bare_source_image_is_a_reference(monkeypatch):
    """An API client that sends only an image gets what the diffusers engine does with it."""
    backend, calls = _klein(monkeypatch)
    out = backend.generate(
        prompt = "p", steps = 4, seed = 1, init_image = _photo(), width = 1024, height = 768
    )
    params, opened, refs = calls[0]
    assert opened == {} and refs == [(512, 384)]
    assert (params.width, params.height) == (1024, 768)
    assert out["workflow"] == "reference"


def test_the_server_request_names_source_mask_and_strength():
    req = build_img_gen_request(
        prompt = "p", init_image = "a", mask_image = "b", strength = 0.5, ref_images = ["c"]
    )
    assert (req["init_image"], req["mask_image"], req["strength"]) == ("a", "b", 0.5)
    assert req["ref_images"] == ["c"]
    plain = build_img_gen_request(prompt = "p", mask_image = "b", strength = 0.5)
    assert not {"init_image", "mask_image", "strength"} & set(plain)
