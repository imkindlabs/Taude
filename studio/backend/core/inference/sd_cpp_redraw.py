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

# What a family with init-image support offers. Extend is an inpaint over a wider canvas.
WORKFLOWS = ("img2img", "inpaint", "outpaint", "upscale")


def _png(image: Any) -> bytes:
    buf = io.BytesIO()
    # Transport only: level 1 is lossless and faster than Pillow's default.
    image.save(buf, format = "PNG", compress_level = 1)
    return buf.getvalue()


@dataclass(frozen = True)
class Redraw:
    workflow: str
    source: Any
    strength: float
    mask: Optional[Any] = None
    # What the model also sees as a reference, so the new part continues the rest of the image.
    reference: Optional[Any] = None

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

    def finish(self, image: Any) -> Any:
        """The model's image with the source's own pixels everywhere outside the mask."""
        if self.mask is None or image.size != self.source.size:
            return image
        from PIL import Image, ImageFilter

        seam = self.mask.filter(ImageFilter.MaxFilter(2 * _SEAM + 1)).filter(
            ImageFilter.GaussianBlur(_SEAM / 2)
        )
        return Image.composite(image.convert("RGB"), self.source, seam)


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
        return Redraw(
            "inpaint",
            source,
            1.0 if strength is None else float(strength),
            mask = mask,
            reference = source if refers else None,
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
