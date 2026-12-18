"""Disk eksternal (HDD/SSD portabel): jelajah, lihat, unduh, salin, tulis, hapus, dan lepas dengan aman."""

from __future__ import annotations

import asyncio
import os
import threading
from typing import Annotated

import anyio

from fastapi import APIRouter, Depends, Query, Request, Response, status
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import FileResponse
from starlette.requests import ClientDisconnect

from app.api.openapi_meta import binary_body
from app.api.v1.files import FILE_SECURITY_HEADERS, write_all
from app.core.dependencies import DbSession, SettingsDep, StorageDep, get_current_user
from app.core.errors import AppError, service_unavailable
from app.models import Role, User
from app.schemas.external import (
    ExternalDiskList,
    ExternalEjectOut,
    ExternalEntryList,
    ExternalEntryOut,
    ExternalExportRequest,
    ExternalFolderCreate,
    ExternalImportRequest,
    ExternalMoveRequest,
    ExternalPathRequest,
    ExternalRenameRequest,
    ExternalSort,
)
from app.schemas.files import FileOut, SortOrder
from app.schemas.user import MessageResponse
from app.services import external_service, file_service, media_service, storage_setup
from app.utils.request_info import client_info

router = APIRouter(
    prefix="/external",
    tags=["external"],
    responses={401: {"description": "Tidak terautentikasi"}, 404: {"description": "Disk/path tidak ditemukan"}},
)


def external_user(user: Annotated[User, Depends(get_current_user)], settings: SettingsDep) -> User:
    if user.role != Role.ADMIN.value and not settings.EXTERNAL_DISKS_ALLOW_USERS:
        raise AppError(403, "admin_required", "Disk eksternal hanya bisa dibuka admin")
    return user


ExternalUser = Annotated[User, Depends(external_user)]
PathQuery = Annotated[str, Query(max_length=4096, description="Path relatif dari akar disk; kosong = akar")]


@router.get("/disks", response_model=ExternalDiskList)
def list_external_disks(user: ExternalUser, settings: SettingsDep) -> ExternalDiskList:
    """Disk USB yang sedang tercolok dan ter-mount. Disk yang dicabut otomatis hilang dari daftar."""
    return ExternalDiskList(items=external_service.list_disks(settings))


@router.get("/disks/{disk_id}/entries", response_model=ExternalEntryList)
def list_external_entries(
    disk_id: str,
    user: ExternalUser,
    settings: SettingsDep,
    path: PathQuery = "",
    sort: ExternalSort = "name",
    order: SortOrder = "asc",
    page: Annotated[int, Query(ge=1)] = 1,
    page_size: Annotated[int, Query(ge=1, le=500)] = 200,
) -> ExternalEntryList:
    """Isi satu folder di disk (folder selalu di atas)."""
    disk, rel, items, total = external_service.list_entries(
        settings, disk_id, path, sort=sort, order=order, page=page, page_size=page_size
    )
    return ExternalEntryList(disk=disk, path=rel, items=items, total=total, page=page, page_size=page_size)


@router.get(
    "/disks/{disk_id}/file",
    response_class=FileResponse,
    responses={200: {"content": {"application/octet-stream": {}}}, 206: {"description": "Partial Content (Range)"}},
)
def get_external_file(
    disk_id: str,
    user: ExternalUser,
    settings: SettingsDep,
    path: PathQuery,
    download: bool = False,
) -> FileResponse:
    """Isi file, mendukung `Range` (streaming video & unduhan yang bisa dilanjutkan).
    `download=true` = `Content-Disposition: attachment`, selain itu `inline`."""
    src = external_service.file_path(settings, disk_id, path)
    return FileResponse(
        src,
        filename=src.name,
        content_disposition_type="attachment" if download else "inline",
        headers={"Cache-Control": "private, no-cache", **FILE_SECURITY_HEADERS},
    )


@router.get(
    "/disks/{disk_id}/thumbnail",
    response_class=FileResponse,
    responses={200: {"content": {"image/jpeg": {}}}, 404: {"description": "Thumbnail tidak tersedia"}},
)
async def external_thumbnail(
    disk_id: str,
    request: Request,
    user: ExternalUser,
    settings: SettingsDep,
    storage: StorageDep,
    path: PathQuery,
) -> FileResponse:
    """Thumbnail JPEG foto/video di disk eksternal; disimpan di cache SSD (disk tidak ditulisi)."""
    src = await run_in_threadpool(external_service.file_path, settings, disk_id, path)
    dest, etag_key = await run_in_threadpool(external_service.cached_thumbnail, storage, src, settings)
    etag = f'"{etag_key}"'
    if request.headers.get("if-none-match") == etag and dest.is_file():
        return Response(status_code=304, headers={"ETag": etag})  # type: ignore[return-value]
    if not dest.is_file():
        gate: asyncio.Semaphore = request.app.state.thumbnail_gate
        try:
            await asyncio.wait_for(gate.acquire(), timeout=media_service.QUEUE_WAIT_SECONDS)
        except TimeoutError:
            raise AppError(
                503, "thumbnail_busy", "Server sedang membuat thumbnail lain, coba lagi", {"Retry-After": "5"}
            ) from None
        try:
            await run_in_threadpool(external_service.make_thumbnail, settings, storage, src, dest)
        finally:
            gate.release()
    return FileResponse(dest, media_type="image/jpeg", headers={"Cache-Control": "private, max-age=86400", "ETag": etag})


@router.post("/disks/{disk_id}/import", response_model=FileOut, status_code=status.HTTP_201_CREATED,
             responses={507: {"description": "Ruang tidak cukup"}})
def import_external_file(
    disk_id: str,
    body: ExternalImportRequest,
    request: Request,
    user: ExternalUser,
    db: DbSession,
    settings: SettingsDep,
    storage: StorageDep,
) -> FileOut:
    """Salin satu file dari disk eksternal ke penyimpanan server (folder `folder_id`, kosong = root).
    File asli di disk tidak diubah. Nama yang sudah dipakai diberi nomor otomatis."""
    row = external_service.import_file(
        db, settings, storage, user, disk_id=disk_id, rel=body.path, folder_id=body.folder_id,
        client=client_info(request),
    )
    return FileOut.from_model(row)


WRITE_RESPONSES = {
    403: {"description": "Bukan admin / server tidak punya izin menulis di folder itu"},
    409: {"description": "Nama sudah dipakai / disk hanya-baca"},
    507: {"description": "Disk eksternal penuh"},
}


@router.post("/disks/{disk_id}/folders", response_model=ExternalEntryOut, status_code=status.HTTP_201_CREATED,
             responses=WRITE_RESPONSES)
def create_external_folder(
    disk_id: str, body: ExternalFolderCreate, user: ExternalUser, settings: SettingsDep
) -> ExternalEntryOut:
    """Buat folder baru di disk eksternal."""
    return external_service.make_folder(settings, disk_id, body.path, body.name)


@router.patch("/disks/{disk_id}/rename", response_model=ExternalEntryOut, responses=WRITE_RESPONSES)
def rename_external_entry(
    disk_id: str, body: ExternalRenameRequest, user: ExternalUser, settings: SettingsDep
) -> ExternalEntryOut:
    """Ganti nama file/folder di disk eksternal (tetap di folder yang sama)."""
    return external_service.rename(settings, disk_id, body.path, body.new_name)


@router.post("/disks/{disk_id}/move", response_model=ExternalEntryOut, responses=WRITE_RESPONSES)
def move_external_entry(
    disk_id: str, body: ExternalMoveRequest, user: ExternalUser, settings: SettingsDep
) -> ExternalEntryOut:
    """Pindahkan file/folder ke folder lain di disk yang sama (nama bentrok diberi nomor)."""
    return external_service.move(settings, disk_id, body.path, body.target)


@router.post("/disks/{disk_id}/delete", response_model=MessageResponse, responses=WRITE_RESPONSES)
def delete_external_entry(
    disk_id: str, body: ExternalPathRequest, user: ExternalUser, settings: SettingsDep
) -> MessageResponse:
    """Hapus PERMANEN file atau folder (beserta isinya) dari disk eksternal. Tidak masuk sampah."""
    external_service.delete(settings, disk_id, body.path)
    return MessageResponse(detail="Dihapus dari disk")


@router.post(
    "/disks/{disk_id}/upload",
    response_model=ExternalEntryOut,
    status_code=status.HTTP_201_CREATED,
    responses={**WRITE_RESPONSES, 411: {"description": "Content-Length wajib"}},
    openapi_extra=binary_body("Isi file mentah (bukan multipart); header Content-Length wajib"),
)
async def upload_external_file(
    disk_id: str,
    request: Request,
    user: ExternalUser,
    settings: SettingsDep,
    filename: Annotated[str, Query(min_length=1, max_length=255)],
    path: PathQuery = "",
) -> ExternalEntryOut:
    """Upload satu file langsung ke folder `path` di disk eksternal. Nama yang sudah dipakai diberi
    nomor otomatis. File ditulis ke `.part` dulu, jadi upload yang terputus tidak meninggalkan file rusak."""
    raw_length = request.headers.get("content-length")
    if raw_length is None or not raw_length.isdigit():
        raise AppError(411, "length_required", "Header Content-Length wajib diisi")
    length = int(raw_length)
    root, parent, name = await run_in_threadpool(external_service.upload_target, settings, disk_id, path, filename)
    free = await run_in_threadpool(external_service.free_bytes, parent)
    if free is not None and length > free:
        raise AppError(507, "insufficient_storage", "Disk eksternal penuh")
    temp = parent / f".penyimpanan-{os.getpid()}-{threading.get_ident()}-{id(request)}.part"
    with external_service.writing(disk_id):
        try:
            fd = os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644)
        except OSError as exc:
            raise external_service.os_error(exc) from exc
        received = 0
        try:
            try:
                async for piece in request.stream():
                    if not piece:
                        continue
                    if received + len(piece) > length:
                        raise AppError(413, "body_too_large", "Isi request melebihi Content-Length")
                    await anyio.to_thread.run_sync(write_all, fd, piece, received)
                    received += len(piece)
            except ClientDisconnect as exc:
                raise AppError(400, "client_disconnected", "Koneksi terputus saat upload") from exc
            except OSError as exc:
                raise external_service.os_error(exc) from exc
            if received != length:
                raise AppError(400, "body_incomplete", "Isi request lebih pendek dari Content-Length")
            await anyio.to_thread.run_sync(os.fsync, fd)
        except BaseException:
            os.close(fd)
            temp.unlink(missing_ok=True)
            raise
        os.close(fd)
        return await run_in_threadpool(external_service.finish_upload, root, parent, name, temp)


@router.post("/disks/{disk_id}/export", response_model=ExternalEntryOut, status_code=status.HTTP_201_CREATED,
             responses=WRITE_RESPONSES)
def export_to_external(
    disk_id: str,
    body: ExternalExportRequest,
    user: ExternalUser,
    db: DbSession,
    settings: SettingsDep,
    storage: StorageDep,
) -> ExternalEntryOut:
    """Salin file milik Anda dari server ke folder `path` di disk eksternal."""
    row = file_service.get_owned_file(db, user.id, body.file_id)
    return external_service.export_file(settings, storage, disk_id, body.path, row)


@router.post(
    "/disks/{disk_id}/eject",
    response_model=ExternalEjectOut,
    responses={409: {"description": "Disk masih dipakai (ada proses tulis/file terbuka)"},
               503: {"description": "Helper belum terpasang"}},
)
async def eject_external_disk(disk_id: str, user: ExternalUser, settings: SettingsDep) -> ExternalEjectOut:
    """Lepas dengan aman: tulis semua cache ke disk lalu lepas mount-nya. Setelah berhasil, disk aman dicabut.
    Ditolak selama masih ada upload/salin/hapus yang berjalan ke disk ini."""
    external_service.disk_base(settings, disk_id)
    if external_service.active_writes(disk_id) > 0:
        raise AppError(409, "disk_busy", "Masih ada proses tulis ke disk ini; tunggu sampai selesai lalu coba lagi")
    client = storage_setup.client_for(settings)
    try:
        result = await run_in_threadpool(client.call, "eject_external", name=disk_id)
    except storage_setup.HelperUnavailable as exc:
        raise service_unavailable(
            "storage_helper_unavailable", "Helper penyimpanan belum terpasang; jalankan ulang scripts/install_pi.sh"
        ) from exc
    except storage_setup.HelperFailed as exc:
        raise exc.to_app_error() from exc
    return ExternalEjectOut(ejected=str(result.get("ejected", disk_id)))
