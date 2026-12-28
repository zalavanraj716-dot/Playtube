#!/usr/bin/env python3
"""
Builds a byte-exact universal delta patch (playtube_delta.ptd.gz) from the signed release APK.
Unchanged heavy native libraries in lib/*.so (>= 64 KB) are referenced by (name, size, rawSha256)
instead of re-downloaded, typically reducing ~95 MB updates to ~2-4 MB while preserving
100% bit-for-bit Android APK v1/v2/v3 signature validity.
"""
import glob
import gzip
import hashlib
import json
import os
import shutil
import struct
import sys
from datetime import datetime, timezone

MIN_COPY_SIZE = 16384  # 16 KB threshold for unchanged lib/ and assets/ entries
LITERAL_CHUNK = 2 * 1024 * 1024  # 2 MB literal slice cap for low mobile RAM usage


def find_release_apk():
    candidates = sorted(
        glob.glob("app/build/outputs/apk/release/*.apk")
        + glob.glob("app/build/outputs/apk/**/*.apk", recursive=True)
    )
    release_apks = [p for p in candidates if "unsigned" not in os.path.basename(p).lower()]
    if not release_apks:
        raise FileNotFoundError("Only unsigned APKs found — signed release APK required for Delta updates")
    if not release_apks:
        raise FileNotFoundError("No release APK found under app/build/outputs/apk/")
    return release_apks[0]


def parse_zip_raw_entries(data: bytes):
    eocd_min = max(0, len(data) - 65557)
    eocd = data.rfind(b"PK\x05\x06", eocd_min)
    if eocd < 0:
        raise ValueError("ZIP EOCD not found in APK")
    cd_size = struct.unpack_from("<I", data, eocd + 12)[0]
    cd_offset = struct.unpack_from("<I", data, eocd + 16)[0]

    entries = []
    pos = cd_offset
    cd_end = cd_offset + cd_size
    while pos < cd_end:
        if data[pos:pos + 4] != b"PK\x01\x02":
            raise ValueError(f"Bad Central Directory signature at {pos}")
        comp_size = struct.unpack_from("<I", data, pos + 20)[0]
        name_len, extra_len, comment_len = struct.unpack_from("<HHH", data, pos + 28)
        local_hdr_off = struct.unpack_from("<I", data, pos + 42)[0]
        name = data[pos + 46:pos + 46 + name_len].decode("utf-8", errors="replace")
        pos += 46 + name_len + extra_len + comment_len

        if data[local_hdr_off:local_hdr_off + 4] != b"PK\x03\x04":
            raise ValueError(f"Bad Local File Header for {name} at {local_hdr_off}")
        lh_name_len, lh_extra_len = struct.unpack_from("<HH", data, local_hdr_off + 26)
        raw_start = local_hdr_off + 30 + lh_name_len + lh_extra_len
        raw_end = raw_start + comp_size
        entries.append((name, raw_start, raw_end, comp_size))
    return entries


def read_gradle_version():
    vc = int(os.environ.get("GITHUB_RUN_NUMBER", "1") or "1")
    vn = f"1.0.{vc}"
    for gf in ("app/build.gradle.kts", "app/build.gradle"):
        if os.path.exists(gf):
            txt = open(gf, encoding="utf-8", errors="ignore").read()
            import re
            m_vc = re.search(r'versionCode\s*=?\s*(\d+)', txt)
            m_vn = re.search(r'versionName\s*=?\s*"([^"]+)"', txt)
            if m_vc:
                vc = int(m_vc.group(1))
            if m_vn and "${" not in m_vn.group(1):
                vn = m_vn.group(1)
            else:
                vn = f"4.{vc}"
            break
    return vc, vn


def main():
    apk_path = sys.argv[1] if len(sys.argv) > 1 else find_release_apk()
    out_dir = "delta_out"
    os.makedirs(out_dir, exist_ok=True)

    data = open(apk_path, "rb").read()
    target_sha256 = hashlib.sha256(data).hexdigest()
    entries = parse_zip_raw_entries(data)

    # Select heavy lib/*.so payloads to reference from the already-installed APK
    copy_ranges = []
    for name, raw_start, raw_end, comp_size in entries:
        if (name.startswith("lib/") or name.startswith("assets/")) and comp_size >= MIN_COPY_SIZE:
            raw_hash = hashlib.sha256(data[raw_start:raw_end]).digest()
            copy_ranges.append((raw_start, raw_end, name, comp_size, raw_hash))
    copy_ranges.sort(key=lambda x: x[0])

    # Build PTD1 binary record list
    records = []
    lib_refs = []
    cursor = 0
    for raw_start, raw_end, name, comp_size, raw_hash in copy_ranges:
        if raw_start < cursor:
            continue
        while cursor < raw_start:
            end_chunk = min(raw_start, cursor + LITERAL_CHUNK)
            records.append((1, data[cursor:end_chunk]))
            cursor = end_chunk
        records.append((2, name.encode("utf-8"), comp_size, raw_hash))
        lib_refs.append({
            "name": name,
            "size": comp_size,
            "sha256": raw_hash.hex(),
        })
        cursor = raw_end

    while cursor < len(data):
        end_chunk = min(len(data), cursor + LITERAL_CHUNK)
        records.append((1, data[cursor:end_chunk]))
        cursor = end_chunk

    # Serialize PTD1 stream + gzip compress
    raw_stream = bytearray()
    raw_stream.extend(b"PTD1")
    raw_stream.extend(struct.pack(">I", len(records)))
    for rec in records:
        if rec[0] == 1:
            payload = rec[1]
            raw_stream.append(1)
            raw_stream.extend(struct.pack(">I", len(payload)))
            raw_stream.extend(payload)
        else:
            _, name_b, comp_size, raw_hash = rec
            raw_stream.append(2)
            raw_stream.extend(struct.pack(">H", len(name_b)))
            raw_stream.extend(name_b)
            raw_stream.extend(struct.pack(">I", comp_size))
            raw_stream.extend(raw_hash)

    delta_gz_path = os.path.join(out_dir, "playtube_delta.ptd.gz")
    with gzip.open(delta_gz_path, "wb", compresslevel=9) as gz:
        gz.write(raw_stream)

    # Self-verify replay against source APK so corrupt delta can never ship
    raw_map = {name: (rs, re_) for name, rs, re_, _ in entries}
    verify_hash = hashlib.sha256()
    with gzip.open(delta_gz_path, "rb") as gz:
        assert gz.read(4) == b"PTD1", "Bad magic on verify"
        rec_cnt = struct.unpack(">I", gz.read(4))[0]
        for _ in range(rec_cnt):
            op = gz.read(1)[0]
            if op == 1:
                ln = struct.unpack(">I", gz.read(4))[0]
                verify_hash.update(gz.read(ln))
            elif op == 2:
                nl = struct.unpack(">H", gz.read(2))[0]
                nm = gz.read(nl).decode("utf-8")
                sz = struct.unpack(">I", gz.read(4))[0]
                eh = gz.read(32)
                rs, re_ = raw_map[nm]
                chunk = data[rs:re_]
                assert len(chunk) == sz and hashlib.sha256(chunk).digest() == eh
                verify_hash.update(chunk)
            else:
                raise ValueError(f"Unknown opcode {op}")
    assert verify_hash.hexdigest() == target_sha256, "Delta verification SHA-256 mismatch!"

    full_out = os.path.join(out_dir, "PlayTube-release.apk")
    shutil.copy2(apk_path, full_out)

    vc, vn = read_gradle_version()
    run_num = int(os.environ.get("GITHUB_RUN_NUMBER", "0") or "0")
    commit_msg = os.environ.get("COMMIT_MSG", "").strip() or f"Build #{run_num} improvements & fixes"
    delta_size = os.path.getsize(delta_gz_path)
    full_size = len(data)

    manifest = {
        "format": "PTD1",
        "buildNumber": run_num,
        "versionCode": vc,
        "versionName": vn,
        "builtAt": datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
        "changelog": commit_msg[:180],
        "targetSha256": target_sha256,
        "fullApkSize": full_size,
        "deltaSize": delta_size,
        "savedBytes": max(0, full_size - delta_size),
        "deltaFile": "playtube_delta.ptd.gz",
        "fullApkFile": "PlayTube-release.apk",
        "libRefs": lib_refs,
    }
    manifest_path = os.path.join(out_dir, "ota_manifest.json")
    with open(manifest_path, "w", encoding="utf-8") as mf:
        json.dump(manifest, mf, indent=2)

    print(
        f"[DELTA OK] Full={full_size/1048576:.2f} MB | Delta={delta_size/1048576:.2f} MB "
        f"| Saved={(full_size - delta_size)/1048576:.2f} MB | Refs={len(lib_refs)} | SHA={target_sha256[:12]}"
    )


if __name__ == "__main__":
    main()
