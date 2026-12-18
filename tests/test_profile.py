from __future__ import annotations

import io

from PIL import Image

from tests.conftest import auth_header, create_user_direct, login


def _png(w: int, h: int) -> bytes:
    buf = io.BytesIO()
    Image.new("RGBA", (w, h), (10, 200, 30, 128)).save(buf, "PNG")
    return buf.getvalue()


def test_display_name_and_avatar(make_client):
    client = make_client()
    create_user_direct(client, "budi")
    h = auth_header(login(client, "budi"))
    me = client.get("/api/v1/auth/me", headers=h).json()
    assert me["display_name"] is None and me["avatar_updated_at"] is None

    r = client.patch("/api/v1/auth/me", json={"display_name": "  Budi   Santoso "}, headers=h)
    assert r.status_code == 200 and r.json()["display_name"] == "Budi Santoso"
    assert r.json()["username"] == "budi"
    assert client.patch("/api/v1/auth/me", json={"display_name": ""}, headers=h).json()["display_name"] is None
    assert client.patch("/api/v1/auth/me", json={"display_name": "x" * 65}, headers=h).status_code == 422

    assert client.get("/api/v1/auth/me/avatar", headers=h).status_code == 404
    up = client.put("/api/v1/auth/me/avatar", content=_png(800, 400), headers=h)
    assert up.status_code == 200, up.text
    assert up.json()["avatar_updated_at"] is not None
    img = client.get("/api/v1/auth/me/avatar", headers=h)
    assert img.status_code == 200 and img.headers["content-type"] == "image/jpeg"
    with Image.open(io.BytesIO(img.content)) as im:
        assert im.size == (512, 512)

    bad = client.put("/api/v1/auth/me/avatar", content=b"bukan gambar", headers=h)
    assert bad.status_code == 415 and bad.json()["code"] == "unsupported_image"

    gone = client.delete("/api/v1/auth/me/avatar", headers=h)
    assert gone.json()["avatar_updated_at"] is None
    assert client.get("/api/v1/auth/me/avatar", headers=h).status_code == 404
