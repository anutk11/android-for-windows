#!/usr/bin/env python3
"""
Download and test real-world open-source F-Droid APKs on afw-loader.exe.
All downloaded APKs and temporary files are removed in finally (Rule 5).
"""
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
]


def main():
    work = os.path.join("out", "real_apks")
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work, exist_ok=True)
    passed = 0
    try:
        for name, url in APPS:
            apk = os.path.join(work, f"{name}.apk")
            bmp = os.path.join(work, f"{name}.bmp")
            data_dir = os.path.join(work, f"{name}_data")
            shutil.rmtree(data_dir, ignore_errors=True)
            print(f"\n================ REAL APK: {name} ================", flush=True)
            try:
                urllib.request.urlretrieve(url, apk)
                print(f"[probe] downloaded {os.path.getsize(apk)} bytes", flush=True)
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
            try:
                r = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
                print(f"[probe] {name} exit={r.returncode}", flush=True)
                if r.stdout:
                    print("--- stdout ---\n" + r.stdout[-3500:], flush=True)
                if r.stderr:
                    err_lines = [l for l in r.stderr.splitlines() if "UNPROVEN-DETAIL" not in l and "[audit] UNPROVEN:" not in l]
                    print("--- stderr ---\n" + "\n".join(err_lines)[-4000:], flush=True)
                bmp_ok = False
                if os.path.exists(bmp):
                    v = subprocess.run(
                        [sys.executable, "-I", os.path.join("tools", "build_sample_apk.py"), "verify-bmp", bmp],
                        capture_output=True, text=True
                    )
                    print("[probe] bmp:", (v.stdout + v.stderr).strip(), flush=True)
                    bmp_ok = (v.returncode == 0)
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
