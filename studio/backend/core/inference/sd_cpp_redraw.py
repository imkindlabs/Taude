# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Redraws on the native engine: all of a source image (Transform), the painted part of it (Inpaint), the
area around it (Extend), or a larger copy (Upscale). Sizes follow the diffusers engine's."""

from __future__ import annotations

import io
from dataclasses import dataclass
from typing import Any, Optional

MAX_SIDE = 2048
# The diffusers engine's default for a larger copy: keep the image, add detail.
UPSCALE_STRENGTH = 0.35
# Feather between the kept source and the redrawn part, in pixels.
_SEAM = 6
# An editing model copies whatever its reference shows, so the part to redraw is blank there and the words say what
# to do with the blank. Tried on FLUX.2 klein: with the old content left in, the painted part often came back as it was;
# asked to remove a frame it enlarges the picture, so the new part no longer meets the kept one.
_BLANK = (255, 255, 255)
_FILL = "Replace the white spot with a natural part of the picture: {}"
_CONTINUE = (
    "Fill the white spaces according to the image. Outpaint as a seamless 2D perspective extension of the scene. {}"
)
# The model's light and color drift a little over the whole image. They are matched on a grid of cells this wide, from
# the cells within reach of the seam. Cells that differ by more than the limit show something else, so they do not count.
_CELL = 16
_REACH = 4
_MATCH_LIMIT = 48.0

# What a family with init-image support offers. Extend is an inpaint over a wider canvas.
WORKFLOWS = ("img2img", "inpaint", "outpaint", "upscale")


def _png(image: Any) -> bytes:
    buf = io.BytesIO()
    # Transport only: level 1 is lossless and faster than Pillow's default.
    image.save(buf, format = "PNG", compress_level = 1)
    return buf.getvalue()


def _match_seam(image: Any, source: Any, mask: Any) -> Any:
    """``image`` with the redrawn part shifted to the light and color the kept part has beside it."""
    import numpy as np
    from PIL import Image

    width, height = source.size
    grid = (max(1, width // _CELL), max(1, height // _CELL))

    def cells(picture: Any) -> Any:
        return np.asarray(picture.resize(grid, Image.BOX), np.float32)

    kept = cells(mask) == 0
    redrawn = np.argwhere(~kept)
    near = np.zeros_like(kept)
    for dy in range(-_REACH, _REACH + 1):
        for dx in range(-_REACH, _REACH + 1):
            ys = np.clip(redrawn[:, 0] + dy, 0, grid[1] - 1)
            xs = np.clip(redrawn[:, 1] + dx, 0, grid[0] - 1)
            near[ys, xs] = True
    difference = cells(source) - cells(image)
    kept &= np.abs(difference).max(-1) <= _MATCH_LIMIT
    band = np.argwhere(near & kept)
    if not len(band):
        return image
    known = difference[band[:, 0], band[:, 1]]
    shift = np.where(kept[..., None], difference, 0.0).astype(np.float32)
    # In slices: a large canvas has thousands of cells on both sides.
    for start in range(0, len(redrawn), 512):
        part = redrawn[start : start + 512]
        distance = ((part[:, None, :] - band[None, :, :]) ** 2).sum(-1).astype(np.float32)
        weight = (distance + 1.0) ** -1.5
        shift[part[:, 0], part[:, 1]] = weight @ known / weight.sum(1, keepdims = True)
    smooth = np.stack(
        [
            np.asarray(Image.fromarray(shift[..., c]).resize((width, height), Image.BICUBIC))
            for c in range(3)
        ],
        -1,
    )
    return Image.fromarray(
        np.clip(np.asarray(image, np.float32) + smooth, 0, 255).astype(np.uint8)
    )


def _keeps_a_rectangle(mask: Any) -> bool:
    """Whether the kept part is one whole rectangle, which is a picture on a wider canvas and not a painted spot."""
    kept = mask.point(lambda value: 0 if value else 255)
    box = kept.getbbox()
    return box is not None and kept.crop(box).getextrema() == (255, 255)


@dataclass(frozen = True)
class Redraw:
    workflow: str
    source: Any
    strength: float
    mask: Optional[Any] = None
    # What the model also sees as a reference, so the new part continues the rest of the image.
    reference: Optional[Any] = None
    # How the request is put to a model that works from instructions; {} takes the user's words.
    instruction: Optional[str] = None

    @property
    def size(self) -> tuple[int, int]:
        return self.source.size

    @property
    def source_png(self) -> bytes:
        return _png(self.source)

    @property
    def mask_png(self) -> Optional[bytes]:
        return None if self.mask is None else _png(self.mask)

    @property
    def reference_pngs(self) -> list[bytes]:
        return [] if self.reference is None else [_png(self.reference)]

    def prompt(self, words: str) -> str:
        return self.instruction.format(words) if self.instruction else words

    def finish(self, image: Any) -> Any:
        """The model's image with the source's own pixels everywhere outside the mask."""
        if self.mask is None or image.size != self.source.size:
            return image
        from PIL import Image, ImageFilter

        seam = self.mask.filter(ImageFilter.MaxFilter(2 * _SEAM + 1)).filter(
            ImageFilter.GaussianBlur(_SEAM / 2)
        )
        return Image.composite(
            _match_seam(image.convert("RGB"), self.source, self.mask), self.source, seam
        )


def supported(fam: Any) -> bool:
    return bool(getattr(fam, "sd_cpp_init_image", False))


def wanted(
    fam: Any,
    init_image: Optional[str],
    mask_image: Optional[str],
    upscale: Optional[float],
    strength: Optional[float],
) -> bool:
    """Whether a request without a named workflow asks for a redraw. On a family that also takes references, a bare
    source image is one of those, as on the diffusers engine; a strength says otherwise."""
    if init_image is None or not supported(fam):
        return False
    if mask_image is not None or (upscale is not None and upscale > 1):
        return True
    return strength is not None or not getattr(fam, "sd_cpp_reference", False)


def prepare(
    fam: Any,
    init_image: str,
    mask_image: Optional[str],
    upscale: Optional[float],
    strength: Optional[float],
    width: Optional[int],
    height: Optional[int],
) -> Redraw:
    from PIL import Image

    from core.inference.diffusion import (
        _clamp_max_side,
        _fit_within,
        _snap_to_multiple,
        decode_b64_image,
    )
    from core.inference.diffusion_hires import hires_target_size
    from core.inference.image_color import condition_srgb

    multiple = int(getattr(fam, "dimension_multiple", 16) or 16)
    source = condition_srgb(decode_b64_image(init_image, mode = "RGB"), in_place = True)
    refers = bool(getattr(fam, "sd_cpp_reference", False))

    if mask_image is not None:
        source = _snap_to_multiple(_clamp_max_side(source, MAX_SIDE), multiple)
        mask = decode_b64_image(mask_image, mode = "L")
        if mask.size != source.size:
            mask = mask.resize(source.size, Image.NEAREST)
        if mask.getbbox() is None:
            raise ValueError("The mask is empty: paint the part of the image to replace.")
        strength = 1.0 if strength is None else float(strength)
        reference = source if refers else None
        instruction = None
        # Below full strength the user asked for something close to what is there.
        if refers and strength >= 1.0:
            reference = source.copy()
            reference.paste(_BLANK, (0, 0), mask)
            instruction = _CONTINUE if _keeps_a_rectangle(mask) else _FILL
        return Redraw(
            "inpaint",
            source,
            strength,
            mask = mask,
            reference = reference,
            instruction = instruction,
        )

    if upscale is not None and upscale > 1:
        original = source
        target = hires_target_size(
            *source.size, min(float(upscale), 4.0), multiple = multiple, max_side = MAX_SIDE
        )
        if max(target) <= max(source.size):
            raise ValueError(
                f"Upscale would not enlarge this image: its longest side ({max(source.size)}px) already meets "
                f"the {MAX_SIDE}px output limit. Use a smaller source image."
            )
        return Redraw(
            "upscale",
            source.resize(target, Image.LANCZOS),
            UPSCALE_STRENGTH if strength is None else float(strength),
            reference = original if refers else None,
        )

    source = _fit_within(source, min(MAX_SIDE, width or 1024), min(MAX_SIDE, height or 1024))
    return Redraw(
        "img2img",
        _snap_to_multiple(source, multiple),
        0.6 if strength is None else float(strength),
    )
