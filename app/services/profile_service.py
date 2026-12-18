"""Profil pengguna: nama tampilan dan foto profil (disimpan di <storage>/avatars/<id>.jpg)."""

from __future__ import annotations

import io
import os
from pathlib import Path

from app.core.errors import AppError, unprocessable
from app.database.types import utcnow
from app.models import User
from app.services.storage_paths import DIR_MODE, StoragePaths

AVATAR_SIZE = 512
AVATAR_MAX_BYTES = 15 * 1024 * 1024
AVATAR_MAX_PIXELS = 50_000_000


def avatar_path(storage: StoragePaths, user_id: int) -> Path:
    return storage.root / "avatars" / f"{int(user_id)}.jpg"


def clean_display_name(raw: str | None) -> str | None:
    if raw is None:
        return None
    name = " ".join(raw.split())
    if any(ord(ch) < 32 for ch in name):
        raise unprocessable("invalid_name", "Nama tidak boleh berisi karakter kontrol")
    return name or None


def save_avatar(storage: StoragePaths, user: User, data: bytes) -> None:
    """Potong jadi persegi di tengah, perkecil ke 512 px, simpan sebagai JPEG."""
    from PIL import Image, ImageOps

    try:
        with Image.open(io.BytesIO(data)) as source:
            width, height = source.size
            if width * height > AVATAR_MAX_PIXELS:
                raise unprocessable("image_too_large", "Resolusi gambar terlalu besar")
            source.draft("RGB", (AVATAR_SIZE * 2, AVATAR_SIZE * 2))
            oriented = ImageOps.exif_transpose(source)
            if oriented.mode in ("RGBA", "LA", "P"):
                rgba = oriented.convert("RGBA")
                rgb = Image.new("RGB", rgba.size, (255, 255, 255))
                rgb.paste(rgba, mask=rgba.getchannel("A"))
            else:
                rgb = oriented.convert("RGB")
            final = ImageOps.fit(rgb, (AVATAR_SIZE, AVATAR_SIZE), Image.Resampling.LANCZOS)
    except (Image.UnidentifiedImageError, Image.DecompressionBombError, OSError) as exc:
        raise AppError(415, "unsupported_image", "File bukan gambar yang didukung (JPEG, PNG, WebP)") from exc
    dest = avatar_path(storage, user.id)
    dest.parent.mkdir(parents=True, exist_ok=True, mode=DIR_MODE)
    temp = dest.with_suffix(".part")
    final.save(temp, "JPEG", quality=88)
    os.replace(temp, dest)
    user.avatar_updated_at = utcnow()


def delete_avatar(storage: StoragePaths, user: User) -> None:
    avatar_path(storage, user.id).unlink(missing_ok=True)
    user.avatar_updated_at = None
