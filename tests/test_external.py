from __future__ import annotations

import io
import os
from pathlib import Path

import pytest
from PIL import Image

from tests.conftest import auth_header, create_user_direct, login

API = "/api/v1/external"


@pytest.fixture
def ext(make_client, tmp_path: Path):
    media = tmp_path / "media"
    disk = media / "HDD_Saya"
    (disk / "Foto" / "2024").mkdir(parents=True)
    (disk / "System Volume Information").mkdir()
    (disk / "catatan.txt").write_text("halo dunia")
    buf = io.BytesIO()
    Image.new("RGB", (64, 48), (200, 50, 50)).save(buf, "JPEG")
    (disk / "Foto" / "pantai.jpg").write_bytes(buf.getvalue())
    (disk / "Foto" / "besar.bin").write_bytes(b"x" * 5000)
    outside = tmp_path / "rahasia.txt"
    outside.write_text("jangan bocor")
    os.symlink(outside, disk / "tautan.txt")
    client = make_client(EXTERNAL_DISKS_ROOT=media, EXTERNAL_DISKS_REQUIRE_MOUNT=False)
    create_user_direct(client, "admin", role="admin")
    create_user_direct(client, "budi")
    return client, auth_header(login(client, "admin")), auth_header(login(client, "budi")), disk


def test_list_disks_and_entries(ext):
    client, admin, _, _ = ext
    disks = client.get(f"{API}/disks", headers=admin).json()["items"]
    assert [d["id"] for d in disks] == ["HDD_Saya"]
    assert disks[0]["label"] == "HDD Saya"

    root = client.get(f"{API}/disks/HDD_Saya/entries", headers=admin).json()
    names = [e["name"] for e in root["items"]]
    # Folder di atas; folder sistem dan symlink keluar disk disembunyikan.
    assert names == ["Foto", "catatan.txt"]
    assert root["items"][0]["is_dir"] is True

    sub = client.get(f"{API}/disks/HDD_Saya/entries", params={"path": "Foto", "sort": "size", "order": "desc"},
                     headers=admin).json()
    assert [e["name"] for e in sub["items"]] == ["2024", "besar.bin", "pantai.jpg"]
    photo = next(e for e in sub["items"] if e["name"] == "pantai.jpg")
    assert photo["path"] == "Foto/pantai.jpg" and photo["media_type"] == "image"


def test_non_admin_forbidden_by_default(ext):
    client, _, user, _ = ext
    resp = client.get(f"{API}/disks", headers=user)
    assert resp.status_code == 403 and resp.json()["code"] == "admin_required"


def test_path_traversal_and_symlink_rejected(ext):
    client, admin, _, _ = ext
    for bad in ("../rahasia.txt", "tautan.txt", "Foto/../../rahasia.txt"):
        resp = client.get(f"{API}/disks/HDD_Saya/file", params={"path": bad}, headers=admin)
        assert resp.status_code == 422, bad
        assert resp.json()["code"] == "invalid_path"
    assert client.get(f"{API}/disks/..%2F/entries", headers=admin).status_code == 404
    assert client.get(f"{API}/disks/Tidak_Ada/entries", headers=admin).json()["code"] == "disk_not_found"
    assert client.get(f"{API}/disks/HDD_Saya/entries", params={"path": "nope"}, headers=admin).json()["code"] == "path_not_found"


def test_file_download_with_range(ext):
    client, admin, _, _ = ext
    resp = client.get(f"{API}/disks/HDD_Saya/file", params={"path": "catatan.txt"}, headers=admin)
    assert resp.status_code == 200 and resp.content == b"halo dunia"
    assert resp.headers["content-disposition"].startswith("inline")
    part = client.get(f"{API}/disks/HDD_Saya/file", params={"path": "catatan.txt", "download": "true"},
                      headers={**admin, "Range": "bytes=5-"})
    assert part.status_code == 206 and part.content == b"dunia"
    assert part.headers["content-disposition"].startswith("attachment")
    folder = client.get(f"{API}/disks/HDD_Saya/file", params={"path": "Foto"}, headers=admin)
    assert folder.json()["code"] == "not_a_file"


def test_thumbnail_cached_and_disk_untouched(ext):
    client, admin, _, disk = ext
    before = sorted(p.relative_to(disk).as_posix() for p in disk.rglob("*"))
    resp = client.get(f"{API}/disks/HDD_Saya/thumbnail", params={"path": "Foto/pantai.jpg"}, headers=admin)
    assert resp.status_code == 200 and resp.headers["content-type"] == "image/jpeg"
    etag = resp.headers["etag"]
    again = client.get(f"{API}/disks/HDD_Saya/thumbnail", params={"path": "Foto/pantai.jpg"},
                       headers={**admin, "If-None-Match": etag})
    assert again.status_code == 304
    txt = client.get(f"{API}/disks/HDD_Saya/thumbnail", params={"path": "catatan.txt"}, headers=admin)
    assert txt.status_code == 404 and txt.json()["code"] == "thumbnail_unavailable"
    assert sorted(p.relative_to(disk).as_posix() for p in disk.rglob("*")) == before


def test_import_copies_into_server(ext):
    client, admin, _, disk = ext
    resp = client.post(f"{API}/disks/HDD_Saya/import", json={"path": "Foto/pantai.jpg"}, headers=admin)
    assert resp.status_code == 201, resp.text
    out = resp.json()
    assert out["name"] == "pantai.jpg" and out["media_type"] == "image"
    again = client.post(f"{API}/disks/HDD_Saya/import", json={"path": "Foto/pantai.jpg"}, headers=admin)
    assert again.json()["name"] == "pantai (1).jpg"
    listed = client.get("/api/v1/files", headers=admin).json()
    assert listed["total"] == 2
    assert (disk / "Foto" / "pantai.jpg").is_file()  # asli tetap ada


def test_disabled(make_client, tmp_path):
    client = make_client(EXTERNAL_DISKS_ROOT=tmp_path, EXTERNAL_DISKS_REQUIRE_MOUNT=False, EXTERNAL_DISKS_ENABLED=False)
    create_user_direct(client, "admin", role="admin")
    headers = auth_header(login(client, "admin"))
    assert client.get(f"{API}/disks", headers=headers).json()["items"] == []
