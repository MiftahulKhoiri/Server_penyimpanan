"""Disk eksternal (HDD/SSD portabel) yang dibaca langsung tanpa diindeks ke database.

Disk USB di-mount otomatis ke EXTERNAL_DISKS_ROOT/<nama> oleh aturan udev
(lihat deploy/99-penyimpanan-external.rules). Pengguna bisa membaca, menulis (upload, folder
baru, ganti nama) dan menghapus. Semua path dari klien diselesaikan lalu dicek tetap berada di
dalam disk (symlink keluar disk ditolak). Operasi tulis dihitung per disk supaya "Lepas dengan
aman" menolak selama masih ada yang menulis.
"""

from __future__ import annotations

import hashlib
import mimetypes
import os
import re
import shutil
import stat
import threading
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import UTC, datetime
from pathlib import Path

from sqlalchemy.orm import Session

from app.core.config import Settings
from app.core.errors import AppError, conflict, not_found, unprocessable
from app.models import StoredFile, User
from app.schemas.external import ExternalDiskOut, ExternalEntryOut, ExternalSort
from app.services import file_service, media_service
from app.services.storage_paths import DIR_MODE, StoragePaths
from app.utils.filenames import numbered_name, validate_name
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


# ---------------- Tulis / hapus ----------------
_writers: dict[str, int] = {}
_writers_lock = threading.Lock()


@contextmanager
def writing(disk_id: str) -> Iterator[None]:
    """Tandai disk sedang ditulisi (dipakai "Lepas dengan aman" untuk menolak pelepasan)."""
    with _writers_lock:
        _writers[disk_id] = _writers.get(disk_id, 0) + 1
    try:
        yield
    finally:
        with _writers_lock:
            _writers[disk_id] -= 1
            if _writers[disk_id] <= 0:
                del _writers[disk_id]


def active_writes(disk_id: str) -> int:
    with _writers_lock:
        return _writers.get(disk_id, 0)


def ensure_writable(settings: Settings, disk_id: str) -> Path:
    base = disk_base(settings, disk_id)
    _, ro = _mount_info(base)
    if settings.EXTERNAL_DISKS_REQUIRE_MOUNT and ro:
        raise conflict("disk_read_only", "Disk ini terpasang hanya-baca (filesystem rusak atau tidak didukung untuk ditulis)")
    return base


def _clean_name(raw: str) -> str:
    try:
        return validate_name(raw)
    except ValueError as exc:
        raise unprocessable("invalid_name", str(exc)) from exc


def os_error(exc: OSError) -> AppError:
    if isinstance(exc, PermissionError):
        return AppError(403, "permission_denied", "Server tidak punya izin menulis di lokasi ini")
    if exc.errno == 28:  # ENOSPC
        return AppError(507, "insufficient_storage", "Disk eksternal penuh")
    if exc.errno == 30:  # EROFS
        return conflict("disk_read_only", "Disk ini terpasang hanya-baca")
    return AppError(500, "disk_io_error", f"Gagal menulis ke disk: {exc.strerror or exc}")


def _dir_target(settings: Settings, disk_id: str, rel: str) -> tuple[Path, Path]:
    ensure_writable(settings, disk_id)
    root, target = resolve(settings, disk_id, rel)
    if not target.is_dir():
        raise AppError(422, "not_a_directory", "Path ini adalah file, bukan folder")
    return root, target


def unique_child(parent: Path, name: str) -> Path:
    candidate = parent / name
    number = 1
    while candidate.exists() or candidate.is_symlink():
        candidate = parent / numbered_name(name, number)
        number += 1
    return candidate


def make_folder(settings: Settings, disk_id: str, rel: str, name: str) -> ExternalEntryOut:
    root, parent = _dir_target(settings, disk_id, rel)
    target = parent / _clean_name(name)
    if target.exists():
        raise conflict("name_conflict", "Sudah ada file/folder dengan nama itu")
    with writing(disk_id):
        try:
            target.mkdir()
        except OSError as exc:
            raise os_error(exc) from exc
    return _entry(root, target, target.stat())


def rename(settings: Settings, disk_id: str, rel: str, new_name: str) -> ExternalEntryOut:
    ensure_writable(settings, disk_id)
    root, src = resolve(settings, disk_id, rel)
    if src == root:
        raise unprocessable("invalid_path", "Akar disk tidak bisa diganti nama")
    dest = src.parent / _clean_name(new_name)
    if dest.exists() and dest != src:
        raise conflict("name_conflict", "Sudah ada file/folder dengan nama itu")
    with writing(disk_id):
        try:
            src.rename(dest)
        except OSError as exc:
            raise os_error(exc) from exc
    return _entry(root, dest, dest.stat())


def move(settings: Settings, disk_id: str, rel: str, target_dir: str) -> ExternalEntryOut:
    """Pindahkan file/folder ke folder lain di disk yang sama. Nama bentrok diberi nomor "(1)"."""
    root, dest_dir = _dir_target(settings, disk_id, target_dir)
    _, src = resolve(settings, disk_id, rel)
    if src == root:
        raise unprocessable("invalid_path", "Akar disk tidak bisa dipindah")
    if src.parent == dest_dir:
        return _entry(root, src, src.stat())
    if src.is_dir() and (dest_dir == src or dest_dir.is_relative_to(src)):
        raise conflict("folder_cycle", "Folder tidak bisa dipindah ke dalam dirinya sendiri")
    dest = unique_child(dest_dir, src.name)
    with writing(disk_id):
        try:
            src.rename(dest)
        except OSError as exc:
            raise os_error(exc) from exc
    return _entry(root, dest, dest.stat())


def delete(settings: Settings, disk_id: str, rel: str) -> None:
    """Hapus PERMANEN file atau folder (beserta isinya) dari disk eksternal."""
    ensure_writable(settings, disk_id)
    root, target = resolve(settings, disk_id, rel)
    if target == root:
        raise unprocessable("invalid_path", "Akar disk tidak bisa dihapus")
    with writing(disk_id):
        try:
            if target.is_dir() and not target.is_symlink():
                shutil.rmtree(target)
            else:
                target.unlink()
        except OSError as exc:
            raise os_error(exc) from exc


def upload_target(settings: Settings, disk_id: str, rel: str, filename: str) -> tuple[Path, Path, str]:
    """(root, folder tujuan, nama bersih) untuk upload; file ditulis ke .part lalu di-rename."""
    root, parent = _dir_target(settings, disk_id, rel)
    return root, parent, _clean_name(filename)


def finish_upload(root: Path, parent: Path, name: str, temp: Path) -> ExternalEntryOut:
    dest = unique_child(parent, name)
    try:
        temp.rename(dest)
    except OSError as exc:
        temp.unlink(missing_ok=True)
        raise os_error(exc) from exc
    return _entry(root, dest, dest.stat())


def export_file(
    settings: Settings, storage: StoragePaths, disk_id: str, rel: str, row: StoredFile
) -> ExternalEntryOut:
    """Salin file dari server ke folder di disk eksternal (nama bentrok diberi nomor)."""
    root, parent = _dir_target(settings, disk_id, rel)
    src = file_service.physical_path(storage, row)
    dest = unique_child(parent, row.name)
    temp = parent / f".penyimpanan-{os.getpid()}-{threading.get_ident()}.part"
    with writing(disk_id):
        try:
            shutil.copyfile(src, temp)
            with open(temp, "rb") as fh:
                os.fsync(fh.fileno())
            temp.rename(dest)
        except OSError as exc:
            temp.unlink(missing_ok=True)
            raise os_error(exc) from exc
    return _entry(root, dest, dest.stat())


def free_bytes(path: Path) -> int | None:
    try:
        st = os.statvfs(path)
    except OSError:
        return None
    return st.f_bavail * st.f_frsize
