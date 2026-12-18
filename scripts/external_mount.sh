#!/usr/bin/env bash
# Mount / lepas disk USB untuk fitur "Disk eksternal" (dipanggil penyimpanan-external@.service).
#
#   external_mount.sh mount   sdb1
#   external_mount.sh unmount sdb1
#
# Disk di-mount BACA-TULIS (NTFS/exFAT/FAT dimiliki user layanan supaya server bisa menulis).
# Kalau mount baca-tulis gagal (mis. NTFS "dirty"/hibernasi Windows), dicoba ulang hanya-baca.
# Tidak pernah memformat. Disk yang sudah ter-mount di tempat lain atau tercatat di /etc/fstab
# (mis. HDD backup) dilewati. Lepas dengan aman lewat aplikasi (helper: op eject_external).
set -euo pipefail

ROOT="${EXTERNAL_DISKS_ROOT:-/media/penyimpanan}"
STATE_DIR=/run/penyimpanan-external
READONLY_LIST="${EXTERNAL_READONLY_LIST:-/etc/server-penyimpanan/external-readonly}"
SERVICE_USER="${SERVICE_USER:-penyimpanan}"
action="${1:?mount|unmount}"
kname="${2:?nama perangkat}"
case "$kname" in *[!A-Za-z0-9_-]*) echo "nama perangkat tidak valid: $kname" >&2; exit 1 ;; esac
dev="/dev/$kname"
state="$STATE_DIR/$kname"

log() { echo "external_mount: $*"; logger -t penyimpanan-external -- "$*" 2>/dev/null || true; }

do_unmount() {
    [ -f "$state" ] || exit 0
    mp="$(cat "$state")"
    case "$mp" in "$ROOT"/*) ;; *) rm -f "$state"; exit 0 ;; esac
    if mountpoint -q "$mp"; then
        umount "$mp" 2>/dev/null || umount -l "$mp" || true
    fi
    rmdir "$mp" 2>/dev/null || true
    rm -f "$state"
    log "dilepas: $dev dari $mp"
}

do_mount() {
    [ -b "$dev" ] || { log "$dev tidak ada"; exit 0; }
    if findmnt -rn -S "$dev" >/dev/null 2>&1; then
        log "$dev sudah ter-mount di tempat lain, dilewati"; exit 0
    fi
    fstype="$(blkid -o value -s TYPE "$dev" 2>/dev/null || true)"
    uuid="$(blkid -o value -s UUID "$dev" 2>/dev/null || true)"
    label="$(blkid -o value -s LABEL "$dev" 2>/dev/null || true)"
    # Disk tujuan "Pindahkan penyimpanan" mode otomatis: jangan di-mount sebagai disk eksternal,
    # serahkan ke helper (berjalan di unit terpisah).
    if [ -n "$uuid" ] && python3 -I "$(dirname "$(readlink -f "$0")")/storage_helper.py" --auto-migrate "$uuid"; then
        log "$dev ($uuid) adalah tujuan pindah penyimpanan otomatis; pemindahan dimulai"; exit 0
    fi
    if [ -n "$uuid" ] && grep -Eq "^[[:space:]]*UUID=\"?${uuid}\"?[[:space:]]" /etc/fstab; then
        log "$dev ($uuid) tercatat di /etc/fstab, dilewati"; exit 0
    fi
    uid="$(getent passwd "$SERVICE_USER" | cut -d: -f3 || true)"
    uid="${uid:-0}"
    gid="$(getent group "$SERVICE_USER" | cut -d: -f3 || true)"
    gid="${gid:-0}"
    base="nosuid,nodev,noexec,noatime"
    case "$fstype" in
        ntfs)
            types=(ntfs3 ntfs-3g)
            opts="$base,uid=$uid,gid=$gid,umask=0022" ;;
        exfat|vfat)
            types=("$fstype")
            opts="$base,uid=$uid,gid=$gid,umask=0022" ;;
        ext2|ext3|ext4|xfs|btrfs|f2fs)
            types=("$fstype")
            opts="$base" ;;
        *)
            log "$dev: filesystem '$fstype' tidak didukung, dilewati"; exit 0 ;;
    esac

    # Nama folder dari label (atau UUID / nama perangkat), hanya huruf, angka, . _ -
    name="$(printf '%s' "${label:-${uuid:-$kname}}" | tr -c 'A-Za-z0-9._-' '_' | sed -e 's/^[._-]*//' | cut -c1-48)"
    name="${name:-$kname}"
    mp="$ROOT/$name"
    n=2
    while [ -e "$mp" ] && { mountpoint -q "$mp" || [ -n "$(ls -A "$mp" 2>/dev/null)" ]; }; do
        mp="$ROOT/${name}_$n"; n=$((n + 1))
    done
    install -d -m 0755 "$ROOT" "$mp" "$STATE_DIR"

    # Disk yang dicatat hanya-baca (satu UUID per baris) tidak pernah di-mount baca-tulis.
    # ext4 dipasang dengan noload supaya jurnal tidak diputar ulang (tidak ada tulisan ke disk).
    modes="rw ro"
    if [ -n "$uuid" ] && [ -f "$READONLY_LIST" ] && grep -qix "[[:space:]]*${uuid}[[:space:]]*" "$READONLY_LIST"; then
        modes="ro"
        case "$fstype" in ext3|ext4) opts="$opts,noload" ;; esac
        log "$dev ($uuid) tercatat hanya-baca"
    fi
    for mode in $modes; do
        for t in "${types[@]}"; do
            if mount -t "$t" -o "$mode,$opts" "$dev" "$mp" 2>/dev/null; then
                printf '%s\n' "$mp" >"$state"
                log "terpasang: $dev ($fstype) di $mp ($mode)"
                exit 0
            fi
        done
    done
    rmdir "$mp" 2>/dev/null || true
    log "gagal me-mount $dev ($fstype)"
    exit 1
}

case "$action" in
    mount) do_mount ;;
    unmount) do_unmount ;;
    *) echo "aksi tidak dikenal: $action" >&2; exit 2 ;;
esac
