"""Disk eksternal (HDD/SSD portabel) yang dibaca langsung tanpa diindeks ke database.

Disk USB di-mount otomatis read-only ke EXTERNAL_DISKS_ROOT/<nama> oleh aturan udev
(lihat deploy/99-penyimpanan-external.rules). Modul ini hanya MEMBACA: tidak pernah menulis,
mengganti nama, atau menghapus apa pun di disk eksternal. Semua path dari klien diselesaikan
lalu dicek tetap berada di dalam disk (symlink keluar disk ditolak).
"""

from __future__ import annotations

import hashlib
import mimetypes
import os
import re
import shutil
import stat
from datetime import UTC, datetime
from pathlib import Path

from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.errors import AppError, not_found
from app.models import StoredFile, User
from app.schemas.external import ExternalDiskOut, ExternalEntryOut, ExternalSort
from app.services import file_service, media_service
from app.services.storage_paths import DIR_MODE, StoragePaths
from app.utils.mime import media_type_for
from app.utils.request_info import ClientInfo

_DISK_ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
# Folder sistem Windows/Linux yang tidak berguna bagi pengguna.
HIDDEN_NAMES = {"System Volume Information", "$RECYCLE.BIN", "lost+found", ".Trash-1000", ".Spotlight-V100", ".fseventsd"}
COPY_BLOCK = 1024 * 1024


def _mount_info(path: Path) -> tuple[str | None, bool]:
    """(filesystem, read_only) dari /proc/self/mounts untuk mount point `path`."""
    try:
        with open("/proc/self/mounts", encoding="utf-8") as fh:
            lines = fh.readlines()
    except OSError:
        return None, True
    target = str(path)
    found: tuple[str | None, bool] = (None, True)
    for line in lines:
        parts = line.split()
        if len(parts) >= 4 and parts[1].encode().decode("unicode_escape") == target:
            found = (parts[2], "ro" in parts[3].split(","))
    return found


def _disk_out(settings: Settings, base: Path) -> ExternalDiskOut:
    fs, ro = _mount_info(base)
    try:
        usage = shutil.disk_usage(base)
        total, free = usage.total, usage.free
    except OSError:
        total = free = None
    return ExternalDiskOut(
        id=base.name, label=base.name.replace("_", " "), filesystem=fs,
        total_bytes=total, free_bytes=free, read_only=ro,
    )


def _is_disk(settings: Settings, path: Path) -> bool:
    if not path.is_dir() or path.is_symlink():
        return False
    return os.path.ismount(path) if settings.EXTERNAL_DISKS_REQUIRE_MOUNT else True


def list_disks(settings: Settings) -> list[ExternalDiskOut]:
    root = settings.EXTERNAL_DISKS_ROOT
    if not settings.EXTERNAL_DISKS_ENABLED or not root.is_dir():
        return []
    disks = []
    for entry in sorted(root.iterdir(), key=lambda p: p.name.lower()):
        if _DISK_ID_RE.fullmatch(entry.name) and _is_disk(settings, entry):
            disks.append(_disk_out(settings, entry))
    return disks


def disk_base(settings: Settings, disk_id: str) -> Path:
    if not settings.EXTERNAL_DISKS_ENABLED or not _DISK_ID_RE.fullmatch(disk_id):
        raise not_found("disk_not_found", "Disk eksternal tidak ditemukan (sudah dicabut?)")
    base = settings.EXTERNAL_DISKS_ROOT / disk_id
    if not _is_disk(settings, base):
        raise not_found("disk_not_found", "Disk eksternal tidak ditemukan (sudah dicabut?)")
    return base


def resolve(settings: Settings, disk_id: str, rel: str) -> tuple[Path, Path]:
    """(base, target) dengan target dijamin di dalam disk. rel kosong = akar disk."""
    base = disk_base(settings, disk_id)
    if "\x00" in rel:
        raise AppError(422, "invalid_path", "Path tidak valid")
    clean = rel.strip("/")
    root = base.resolve()
    target = (root / clean).resolve() if clean else root
    if target != root and not target.is_relative_to(root):
        raise AppError(422, "invalid_path", "Path keluar dari disk")
    if not target.exists():
        raise not_found("path_not_found", "File atau folder tidak ada di disk")
    return root, target


def _relpath(root: Path, path: Path) -> str:
    return path.relative_to(root).as_posix()


def _entry(root: Path, path: Path, st: os.stat_result) -> ExternalEntryOut:
    is_dir = stat.S_ISDIR(st.st_mode)
    mime = None if is_dir else (mimetypes.guess_type(path.name)[0] or "application/octet-stream")
    return ExternalEntryOut(
        name=path.name,
        path=_relpath(root, path),
        is_dir=is_dir,
        size_bytes=None if is_dir else st.st_size,
        modified_at=datetime.fromtimestamp(st.st_mtime, UTC),
        mime_type=mime,
        media_type=None if mime is None else media_type_for(mime),
    )


def list_entries(
    settings: Settings, disk_id: str, rel: str, *, sort: ExternalSort, order: str, page: int, page_size: int
) -> tuple[ExternalDiskOut, str, list[ExternalEntryOut], int]:
    root, target = resolve(settings, disk_id, rel)
    if not target.is_dir():
        raise AppError(422, "not_a_directory", "Path ini adalah file, bukan folder")
    entries: list[ExternalEntryOut] = []
    try:
        with os.scandir(target) as it:
            for item in it:
                if item.name in HIDDEN_NAMES or item.name.startswith("."):
                    continue
                try:
                    st = item.stat(follow_symlinks=True)
                    resolved = Path(item.path).resolve()
                except OSError:
                    continue
                if not (resolved == root or resolved.is_relative_to(root)):
                    continue  # symlink yang menunjuk ke luar disk
                if not (stat.S_ISDIR(st.st_mode) or stat.S_ISREG(st.st_mode)):
                    continue
                entries.append(_entry(root, Path(item.path), st))
    except PermissionError as exc:
        raise AppError(403, "permission_denied", "Server tidak punya izin membaca folder ini") from exc
    reverse = order == "desc"
    if sort == "size":
        key = lambda e: (e.size_bytes or 0, e.name.lower())  # noqa: E731
    elif sort == "modified":
        key = lambda e: (e.modified_at or datetime.min.replace(tzinfo=UTC), e.name.lower())  # noqa: E731
    else:
        key = lambda e: e.name.lower()  # noqa: E731
    # Folder selalu di atas, apa pun urutannya.
    dirs = sorted((e for e in entries if e.is_dir), key=lambda e: e.name.lower(), reverse=reverse and sort == "name")
    files = sorted((e for e in entries if not e.is_dir), key=key, reverse=reverse)
    ordered = dirs + files
    start = (page - 1) * page_size
    disk = _disk_out(settings, settings.EXTERNAL_DISKS_ROOT / disk_id)
    return disk, _relpath(root, target) if target != root else "", ordered[start:start + page_size], len(ordered)


def file_path(settings: Settings, disk_id: str, rel: str) -> Path:
    _, target = resolve(settings, disk_id, rel)
    if not target.is_file():
        raise AppError(422, "not_a_file", "Path ini adalah folder, bukan file")
    return target


# ---------------- Thumbnail ----------------
def _thumb_cache(storage: StoragePaths) -> Path:
    path = storage.root / ".cache" / "external-thumbs"
    path.mkdir(parents=True, exist_ok=True, mode=DIR_MODE)
    return path


def cached_thumbnail(storage: StoragePaths, src: Path, settings: Settings) -> tuple[Path, str]:
    st = src.stat()
    key = hashlib.sha256(f"{src}|{st.st_size}|{st.st_mtime_ns}|{settings.THUMBNAIL_SIZE}".encode()).hexdigest()
    return _thumb_cache(storage) / f"{key[:40]}.jpg", key[:32]


def make_thumbnail(settings: Settings, storage: StoragePaths, src: Path, dest: Path) -> Path:
    if not settings.THUMBNAIL_ENABLED:
        raise not_found("thumbnail_unavailable", "Thumbnail tidak tersedia")
    if dest.is_file():
        return dest
    mime = mimetypes.guess_type(src.name)[0] or ""
    kind = media_type_for(mime) if mime else "other"
    tmp = dest.with_suffix(".part")
    ok = False
    try:
        if kind == "image":
            ok = media_service._pillow_thumbnail(src, tmp, settings) == media_service._OK  # noqa: SLF001
            if not ok:
                ok = media_service._ffmpeg_thumbnail(src, tmp, settings, None)  # noqa: SLF001
        elif kind == "video":
            ok = media_service._ffmpeg_thumbnail(src, tmp, settings, 1.0)  # noqa: SLF001
        if ok and tmp.is_file():
            os.replace(tmp, dest)
            return dest
    finally:
        tmp.unlink(missing_ok=True)
    raise not_found("thumbnail_unavailable", "Thumbnail tidak tersedia")


# ---------------- Salin ke server ----------------
def import_file(
    db: Session, settings: Settings, storage: StoragePaths, user: User, *,
    disk_id: str, rel: str, folder_id: str | None, client: ClientInfo,
) -> StoredFile:
    """Salin satu file dari disk eksternal ke penyimpanan server. File asli tidak diubah."""
    src = file_path(settings, disk_id, rel)
    target_folder = file_service.resolve_folder_id(db, user.id, folder_id)
    size = src.stat().st_size
    file_service.ensure_extension_allowed(settings, src.name)
    reservation = file_service.reserve_capacity(db, settings, storage, user, size)
    try:
        temp = storage.new_temp_file("copy")
        digest = hashlib.sha256()
        copied = 0
        try:
            with open(src, "rb") as fin, open(temp, "wb") as fout:
                while block := fin.read(COPY_BLOCK):
                    digest.update(block)
                    fout.write(block)
                    copied += len(block)
                fout.flush()
                os.fsync(fout.fileno())
        except BaseException:
            temp.unlink(missing_ok=True)
            raise
        return file_service.finalize_new_file(
            db, settings, storage, user,
            folder_id=target_folder, name=src.name, temp_path=temp, size=copied,
            sha256=digest.hexdigest(), client=client, details={"source": "external", "disk": disk_id},
        )
    finally:
        reservation.release()
