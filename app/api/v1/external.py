"""Disk eksternal (HDD/SSD portabel): jelajah, lihat, unduh, dan salin ke server. Read-only."""

from __future__ import annotations

import asyncio
from typing import Annotated

from fastapi import APIRouter, Depends, Query, Request, Response, status
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import FileResponse

from app.api.v1.files import FILE_SECURITY_HEADERS
from app.core.dependencies import DbSession, SettingsDep, StorageDep, get_current_user
from app.core.errors import AppError
from app.models import Role, User
from app.schemas.external import (
    ExternalDiskList,
    ExternalEntryList,
    ExternalImportRequest,
    ExternalSort,
)
from app.schemas.files import FileOut, SortOrder
from app.services import external_service, media_service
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
