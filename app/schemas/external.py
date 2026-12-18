from __future__ import annotations

from datetime import datetime
from typing import Annotated, Literal

from pydantic import BaseModel, Field

ExternalSort = Literal["name", "size", "modified"]


class ExternalDiskOut(BaseModel):
    id: str
    label: str
    filesystem: str | None
    total_bytes: int | None
    free_bytes: int | None
    read_only: bool


class ExternalDiskList(BaseModel):
    items: list[ExternalDiskOut]


class ExternalEntryOut(BaseModel):
    name: str
    path: str = Field(description="Path relatif dari akar disk, dipisah '/'")
    is_dir: bool
    size_bytes: int | None
    modified_at: datetime | None
    mime_type: str | None
    media_type: str | None


class ExternalEntryList(BaseModel):
    disk: ExternalDiskOut
    path: str
    items: list[ExternalEntryOut]
    total: int
    page: int
    page_size: int


class ExternalImportRequest(BaseModel):
    path: Annotated[str, Field(min_length=1, max_length=4096)]
    folder_id: Annotated[str | None, Field(max_length=36)] = None
