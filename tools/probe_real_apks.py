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


def main():
    work = os.path.join("out", "real_apks")
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work, exist_ok=True)
    passed = 0
    try:
        for name, url in APPS:
            apk = os.path.join(work, f"{name}.apk")
            bmp = os.path.join(work, f"{name}.bmp")
            print(f"\n================ REAL APK: {name} ================", flush=True)
            try:
                real_url = resolve_url(url)
                download_with_timeout(real_url, apk, timeout=60)
                print(f"[probe] downloaded {os.path.getsize(apk)} bytes from {real_url}", flush=True)
            except Exception as e:
                print(f"[probe] download failed: {e}", flush=True)
                continue
            cmd = [
                os.path.join("out", "afw-loader.exe"),
                "--apk", apk,
                "--runtime-dir=out",
                "--headless",
                f"--screenshot={bmp}",
                "--auto-exit=2000",
                "--watchdog=45",
            ]
            if name == "game_2048":
                cmd += ["--inject-click=35,710", "--inject-click=210,610", "--auto-exit=3500"]
            elif name == "aurora_store":
                cmd += ["--inject-click=380,710", "--inject-click=210,585", "--auto-exit=4000"]
            try:
                r = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
                print(f"[probe] {name} exit={r.returncode}", flush=True)
                if r.stdout:
                    print("--- stdout ---\n" + r.stdout[-3500:], flush=True)
                if r.stderr:
                    err_lines = [l for l in r.stderr.splitlines() if "UNPROVEN-DETAIL" not in l and "[audit] UNPROVEN:" not in l]
                    print("--- stderr ---\n" + "\n".join(err_lines)[-4000:], flush=True)
                    exc_hits = []
                    for idx, l in enumerate(err_lines):
                        if ("Exception in thread" in l or "NoSuchMethodError" in l or "NoClassDefFoundError" in l or "UnsatisfiedLinkError" in l) and "SupportSQLiteLock" not in l:
                            exc_hits.extend(err_lines[idx:idx + 8])
                    if exc_hits:
                        print("--- exceptions ---\n" + "\n".join(exc_hits[:40]), flush=True)
                bmp_ok = False
                if os.path.exists(bmp):
                    with open(bmp, "rb") as bf:
                        bdata = bf.read()
                    if len(bdata) >= 54 and bdata[:2] == b"BM":
                        import struct
                        bw = struct.unpack_from("<i", bdata, 18)[0]
                        bh = abs(struct.unpack_from("<i", bdata, 22)[0])
                        bpp = struct.unpack_from("<H", bdata, 28)[0]
                        if bw >= 64 and bh >= 64 and bpp == 32 and len(bdata) >= 54 + bw * bh * 4:
                            pix = memoryview(bdata)[54:54 + bw * bh * 4].cast("I")
                            total_colors = len(set(pix))
                            print(f"[probe] bmp: {bmp} ({bw}x{bh} {bpp}bpp, {total_colors} distinct colors across all pixels)", flush=True)
                            bmp_ok = (total_colors >= 3)
                        else:
                            print(f"[probe] bmp: invalid dimensions {bw}x{bh} {bpp}bpp", flush=True)
                if r.returncode == 0 and bmp_ok:
                    passed += 1
                    print(f"[probe] RESULT {name}: PASS", flush=True)
                else:
                    print(f"[probe] RESULT {name}: FAIL (rc={r.returncode}, bmp_ok={bmp_ok})", flush=True)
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
