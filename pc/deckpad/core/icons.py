"""Custom tile images and background pictures uploaded from the phone (or dropped in by hand).

Every tile image is re-encoded as a PNG of at most 256x256 px, and every background as a JPEG of
at most 1600 px. That also strips anything
unexpected inside the original file. Images are named by content hash, so uploading the
same picture twice stores it once. Tiles refer to them as "img:<name>".
"""
from __future__ import annotations

import hashlib
import io
import re
from pathlib import Path

from PIL import Image, ImageOps, UnidentifiedImageError

MAX_INPUT_BYTES = 4 * 1024 * 1024
MAX_SIDE = 256
MAX_BACKGROUND = 1600
NAME_RE = re.compile(r"^[0-9a-f]{20}\.(png|jpg)$")

Image.MAX_IMAGE_PIXELS = 40_000_000  # refuse "decompression bomb" images


class IconError(Exception):
    pass


class IconStore:
    def __init__(self, folder: Path):
        self.folder = Path(folder)
        self.folder.mkdir(parents=True, exist_ok=True)

    def put(self, data: bytes, background: bool = False) -> str:
        if not data:
            raise IconError("empty image")
        if len(data) > MAX_INPUT_BYTES:
            raise IconError("image is larger than 4 MB")
        try:
            with Image.open(io.BytesIO(data)) as img:
                img.load()
                out = io.BytesIO()
                if background:
                    img = ImageOps.exif_transpose(img).convert("RGB")
                    img.thumbnail((MAX_BACKGROUND, MAX_BACKGROUND), Image.LANCZOS)
                    img.save(out, format="JPEG", quality=85, optimize=True)
                else:
                    img = img.convert("RGBA")
                    img.thumbnail((MAX_SIDE, MAX_SIDE), Image.LANCZOS)
                    img.save(out, format="PNG", optimize=True)
        except (UnidentifiedImageError, OSError, Image.DecompressionBombError) as e:
            raise IconError(f"not a usable image: {e}") from e
        done = out.getvalue()
        name = hashlib.sha256(done).hexdigest()[:20] + (".jpg" if background else ".png")
        path = self.folder / name
        if not path.exists():
            path.write_bytes(done)
        return name

    def get(self, name: str) -> bytes:
        if not isinstance(name, str) or not NAME_RE.match(name):
            raise IconError("bad icon name")
        path = self.folder / name
        if not path.is_file():
            raise IconError("not found")
        return path.read_bytes()
