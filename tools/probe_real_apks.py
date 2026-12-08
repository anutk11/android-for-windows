#!/usr/bin/env python3
"""
Download and test real-world open-source F-Droid APKs on afw-loader.exe.
All downloaded APKs and temporary files are removed in finally (Rule 5).
"""
import json
import os
import shutil
import subprocess
import sys
import urllib.request

APPS = [
    ("vanilla_music",      "https://f-droid.org/repo/ch.blinkenlights.android.vanilla_13200.apk"),
    ("game_2048",          "https://f-droid.org/repo/org.secuso.privacyfriendly2048_100.apk"),
    ("fossify_notes",      "https://f-droid.org/repo/org.fossify.notes_13.apk"),
    ("fossify_music",      "https://f-droid.org/repo/org.fossify.musicplayer_19.apk"),
    ("markor",             "https://f-droid.org/repo/net.gsantner.markor_164.apk"),
    ("opencalculator",     "https://f-droid.org/repo/com.darkempire78.opencalculator_53.apk"),
    ("fossify_clock",      "https://f-droid.org/repo/org.fossify.clock_10.apk"),
    ("fossify_filemanager","https://f-droid.org/repo/org.fossify.filemanager_17.apk"),
    ("mupdf_viewer",       "https://f-droid.org/repo/com.artifex.mupdf.viewer.app_270.apk"),
    ("antennapod",         "https://f-droid.org/repo/de.danoeh.antennapod_3130095.apk"),
    ("aurora_store",       "fdroid:com.aurora.store"),
    ("newpipe",            "fdroid:org.schabi.newpipe"),
    ("foss_browser",       "fdroid:de.baumann.browser"),
    ("k9_mail",            "fdroid:com.fsck.k9"),
    ("gpstest",            "fdroid:com.android.gpstest.osmdroid"),
]


def resolve_url(url: str) -> str:
    if not url.startswith("fdroid:"):
        return url
    pkg = url.split(":", 1)[1]
    api = f"https://f-droid.org/api/v1/packages/{pkg}"
    req = urllib.request.Request(api, headers={"User-Agent": "AndroidForWindows-CI/0.5"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        info = json.loads(resp.read().decode("utf-8"))
    ver = info.get("suggestedVersionCode")
    if not ver and info.get("packages"):
        ver = info["packages"][0].get("versionCode")
    try:
        ver_int = int(ver)
        if ver_int <= 0:
            raise ValueError("non-positive")
    except (TypeError, ValueError):
        raise RuntimeError(f"Invalid F-Droid versionCode for {pkg}: {ver!r}")
    return f"https://f-droid.org/repo/{pkg}_{ver_int}.apk"


def download_with_timeout(url: str, dest: str, timeout: int = 60) -> None:
    req = urllib.request.Request(url, headers={"User-Agent": "AndroidForWindows-CI/0.5"})
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(dest, "wb") as out:
        shutil.copyfileobj(resp, out)


import struct
import zlib


def bmp_to_png(bmp_path: str, png_path: str) -> None:
    """Pure-stdlib 32bpp BMP -> RGB PNG writer (zero external deps)."""
    with open(bmp_path, "rb") as f:
        b = f.read()
    if len(b) < 54 or b[:2] != b"BM":
        return
    w = struct.unpack_from("<i", b, 18)[0]
    h_raw = struct.unpack_from("<i", b, 22)[0]
    h = abs(h_raw)
    bpp = struct.unpack_from("<H", b, 28)[0]
    if bpp != 32 or w <= 0 or h <= 0 or len(b) < 54 + w * h * 4:
        return
    top_down = (h_raw < 0)
    raw = bytearray()
    stride = w * 4
    for y in range(h):
        src_y = y if top_down else (h - 1 - y)
        off = 54 + src_y * stride
        row = b[off:off + stride]
        raw.append(0)
        rgb = bytearray(w * 3)
        rgb[0::3] = row[2::4]
        rgb[1::3] = row[1::4]
        rgb[2::3] = row[0::4]
        raw.extend(rgb)

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(png_path), exist_ok=True)
    with open(png_path, "wb") as out:
        out.write(png)


def run_probe_cmd(label: str, cmd: list, bmp: str, png_dest: str, timeout: int = 60):
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    print(f"[probe] {label} exit={r.returncode}", flush=True)
    if r.stdout:
        print("--- stdout ---\n" + r.stdout[-3500:], flush=True)
    if r.stderr:
        err_lines = [l for l in r.stderr.splitlines() if "UNPROVEN-DETAIL" not in l and "[audit] UNPROVEN:" not in l]
        print("--- stderr ---\n" + "\n".join(err_lines)[-4000:], flush=True)
        exc_hits = []
        for idx, l in enumerate(err_lines):
            if ("Exception in thread" in l or "NoSuchMethodError" in l or "NoClassDefFoundError" in l or "UnsatisfiedLinkError" in l or "ClassCastException" in l or "NullPointerException" in l) and "SupportSQLiteLock" not in l:
                exc_hits.extend(err_lines[idx:idx + 8])
        if exc_hits:
            print("--- exceptions ---\n" + "\n".join(exc_hits[:40]), flush=True)
    bmp_ok = False
    if os.path.exists(bmp):
        with open(bmp, "rb") as bf:
            bdata = bf.read()
        if len(bdata) >= 54 and bdata[:2] == b"BM":
            bw = struct.unpack_from("<i", bdata, 18)[0]
            bh = abs(struct.unpack_from("<i", bdata, 22)[0])
            bpp = struct.unpack_from("<H", bdata, 28)[0]
            if bw >= 64 and bh >= 64 and bpp == 32 and len(bdata) >= 54 + bw * bh * 4:
                pix = memoryview(bdata)[54:54 + bw * bh * 4].cast("I")
                total_colors = len(set(pix))
                print(f"[probe] bmp: {bmp} ({bw}x{bh} {bpp}bpp, {total_colors} distinct colors across all pixels)", flush=True)
                bmp_ok = (total_colors >= 3)
                try:
                    bmp_to_png(bmp, png_dest)
                except Exception as e:
                    print(f"[probe] png export error: {e}", flush=True)
            else:
                print(f"[probe] bmp: invalid dimensions {bw}x{bh} {bpp}bpp", flush=True)
    return r.returncode, bmp_ok


def main():
    work = os.path.join("out", "real_apks")
    shots = os.path.join("out", "probe_shots")
    shutil.rmtree(work, ignore_errors=True)
    shutil.rmtree(shots, ignore_errors=True)
    os.makedirs(work, exist_ok=True)
    os.makedirs(shots, exist_ok=True)
    passed = 0
    try:
        for name, url in APPS:
            apk = os.path.join(work, f"{name}.apk")
            bmp = os.path.join(work, f"{name}.bmp")
            png = os.path.join(shots, f"{name}.png")
            print(f"\n================ REAL APK: {name} ================", flush=True)
            try:
                real_url = resolve_url(url)
                download_with_timeout(real_url, apk, timeout=60)
                print(f"[probe] downloaded {os.path.getsize(apk)} bytes from {real_url}", flush=True)
            except Exception as e:
                print(f"[probe] download failed: {e}", flush=True)
                continue
            base_cmd = [
                os.path.join("out", "afw-loader.exe"),
                "--apk", apk,
                "--runtime-dir=out",
                "--headless",
                f"--screenshot={bmp}",
                "--watchdog=45",
            ]
            try:
                if name == "game_2048":
                    cmd0 = base_cmd + ["--inject-click=35,710", "--inject-click=210,610", "--auto-exit=3000"]
                    rc0, ok0 = run_probe_cmd("game_2048_board", cmd0, bmp, os.path.join(shots, "game_2048_before_swipe.png"))
                    shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
                    cmd1 = base_cmd + [
                        "--inject-click=35,710",
                        "--inject-click=210,610",
                        "--inject-swipe=90,420,330,420",
                        "--inject-swipe=210,280,210,560",
                        "--auto-exit=4500",
                    ]
                    rc1, ok1 = run_probe_cmd("game_2048_after_swipe", cmd1, bmp, png)
                    rc = rc0 or rc1
                    bmp_ok = ok0 and ok1
                elif name == "aurora_store":
                    cmd0 = base_cmd + ["--auto-exit=1800"]
                    rc0, ok0 = run_probe_cmd("aurora_step0_welcome", cmd0, bmp, os.path.join(shots, "aurora_step0_welcome.png"))
                    cmd1 = base_cmd + [
                        "--inject-click=380,710",
                        "--auto-exit=2500",
                    ]
                    rc1, ok1 = run_probe_cmd("aurora_step1_perms", cmd1, bmp, os.path.join(shots, "aurora_step1_perms.png"))
                    cmd2 = base_cmd + [
                        "--inject-click=380,710",
                        "--inject-click=380,710",
                        "--auto-exit=3500",
                    ]
                    rc2, ok2 = run_probe_cmd("aurora_step2_login", cmd2, bmp, os.path.join(shots, "aurora_step2_login.png"))
                    cmd3 = base_cmd + [
                        "--inject-click=210,550",
                        "--auto-exit=12000",
                    ]
                    rc3, ok3 = run_probe_cmd("aurora_step3_anon", cmd3, bmp, png)
                    rc = rc0 or rc1 or rc2 or rc3
                    bmp_ok = ok0 and ok1 and ok2 and ok3
                elif name == "k9_mail":
                    cmd = base_cmd + ["--inject-click=210,565", "--auto-exit=4500"]
                    rc, bmp_ok = run_probe_cmd(name, cmd, bmp, png)
                elif name == "foss_browser":
                    cmd = base_cmd + ["--auto-exit=8000"]
                    rc, bmp_ok = run_probe_cmd(name, cmd, bmp, png)
                elif name == "newpipe":
                    cmd = base_cmd + ["--auto-exit=6000"]
                    rc, bmp_ok = run_probe_cmd(name, cmd, bmp, png)
                else:
                    cmd = base_cmd + ["--auto-exit=2000"]
                    rc, bmp_ok = run_probe_cmd(name, cmd, bmp, png)
                if rc == 0 and bmp_ok:
                    passed += 1
                    print(f"[probe] RESULT {name}: PASS", flush=True)
                else:
                    print(f"[probe] RESULT {name}: FAIL (rc={rc}, bmp_ok={bmp_ok})", flush=True)
            except subprocess.TimeoutExpired as te:
                print(f"[probe] {name} TIMEOUT (60s)", flush=True)
                if te.stdout:
                    out_s = te.stdout.decode("utf-8", "replace") if isinstance(te.stdout, bytes) else te.stdout
                    print("--- stdout ---\n" + out_s[-2500:], flush=True)
                if te.stderr:
                    err_s = te.stderr.decode("utf-8", "replace") if isinstance(te.stderr, bytes) else te.stderr
                    print("--- stderr ---\n" + err_s[-2500:], flush=True)
            # Clean up extracted .afw_data inside out/real_apks between apps
            shutil.rmtree(os.path.join(work, ".afw_data"), ignore_errors=True)
            try:
                os.remove(apk)
            except OSError:
                pass
        print(f"\n[probe] SUMMARY: {passed}/{len(APPS)} real-world F-Droid APKs passed", flush=True)
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
